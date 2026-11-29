package org.persisca.gsmgateway;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.java_websocket.WebSocket;

/** Bounded, authenticated SIP-over-WSS registrar lab. No PSTN/media forwarding. */
final class SipLab {
    private static final long TOKEN_MS=120000, REG_MS=3600000;
    private final SecureRandom random=new SecureRandom();
    private final Map<String,Grant> grants=new ConcurrentHashMap<>();
    private final Map<WebSocket,Grant> peers=new ConcurrentHashMap<>();
    private final Map<WebSocket,Map<String,Long>> registered=new ConcurrentHashMap<>();
    private final Consumer<String> log;
    private static final class Grant {
        final String phone;final long expires;
        Grant(String p,long e){phone=p;expires=e;}
        boolean owns(String p){return phone.equals(p)||(phone+"~video").equals(p);}
    }
    SipLab(Consumer<String> logger){log=logger;}
    synchronized String issue(String phone){
        long now=androidFreeNow();grants.entrySet().removeIf(e->e.getValue().expires<=now);
        if(grants.size()>=64)throw new IllegalStateException("Too many SIP grants");
        byte[] b=new byte[32];random.nextBytes(b);
        String token="Bearer "+Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        grants.put(token,new Grant(phone,now+TOKEN_MS));return token;
    }
    private static long androidFreeNow(){return System.nanoTime()/1000000L;}
    boolean open(WebSocket c,String token,String phone){
        if(token==null||phone==null||token.length()>128)return false;
        Grant g=grants.get(token);
        if(g==null||g.expires<=androidFreeNow()||!g.phone.equals(phone))return false;
        peers.put(c,g);registered.put(c,new ConcurrentHashMap<>());log.accept("SIP WSS transport authenticated");return true;
    }
    boolean has(WebSocket c){return peers.containsKey(c);}
    void close(WebSocket c){peers.remove(c);registered.remove(c);}
    static final class Request {
        final String method,uri;final Map<String,List<String>> headers=new LinkedHashMap<>();
        Request(String wire){
            if(wire.length()>65536||wire.indexOf('\0')>=0)throw new IllegalArgumentException();
            int end=wire.indexOf("\r\n\r\n");if(end<0)throw new IllegalArgumentException();
            String[] lines=wire.substring(0,end).split("\r\n",-1);
            String[] first=lines[0].split(" ",-1);
            if(first.length!=3||!"SIP/2.0".equals(first[2])||!first[0].matches("[A-Z]{3,20}")||!first[1].startsWith("sip:"))throw new IllegalArgumentException();
            method=first[0];uri=first[1];
            for(int i=1;i<lines.length;i++){
                int sep=lines[i].indexOf(':');if(sep<=0||lines[i].length()>8192||lines[i].startsWith(" ")||lines[i].startsWith("\t"))throw new IllegalArgumentException();
                String k=lines[i].substring(0,sep).trim().toLowerCase(Locale.ROOT);
                switch(k){case "v":k="via";break;case "f":k="from";break;case "t":k="to";break;case "i":k="call-id";break;case "m":k="contact";break;case "l":k="content-length";break;}
                if(!k.matches("[a-z0-9-]+"))throw new IllegalArgumentException();
                headers.computeIfAbsent(k,x->new ArrayList<>()).add(lines[i].substring(sep+1).trim());
            }
            for(String k:Arrays.asList("from","to","call-id","cseq"))if(headers.getOrDefault(k,Collections.emptyList()).size()!=1||one(k).isEmpty())throw new IllegalArgumentException();
            if(one("via").isEmpty()||!one("cseq").matches("[0-9]+ "+method))throw new IllegalArgumentException();
            List<String> lengths=headers.getOrDefault("content-length",Collections.emptyList());
            int bytes=wire.substring(end+4).getBytes(StandardCharsets.UTF_8).length;
            if(lengths.size()>1||(lengths.isEmpty()?bytes!=0:Integer.parseInt(lengths.get(0))!=bytes))throw new IllegalArgumentException();
        }
        String one(String k){List<String> a=headers.get(k);return a==null||a.isEmpty()?"":a.get(0);}
    }
    static String sipUser(String value){
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("(?i)sips?:([A-Za-z0-9._~+%-]+)@").matcher(value);
        return m.find()?m.group(1):"";
    }
    static int expiry(Request r){
        String exp=r.one("expires");java.util.regex.Matcher m=java.util.regex.Pattern.compile("(?i);expires=([0-9]+)(?:;|$)").matcher(r.one("contact"));
        if(m.find())exp=m.group(1);
        if(exp.isEmpty())return 3600;
        int n=Integer.parseInt(exp);if(n<0)throw new IllegalArgumentException();return Math.min(n,3600);
    }
    static String response(Request r,int code,String reason,String extra){
        StringBuilder b=new StringBuilder("SIP/2.0 ").append(code).append(" ").append(reason).append("\r\n");
        for(String v:r.headers.get("via"))b.append("Via: ").append(v).append("\r\n");
        String to=r.one("to");if(code>100&&!to.toLowerCase(Locale.ROOT).contains(";tag="))to+=";tag="+UUID.nameUUIDFromBytes(r.one("call-id").getBytes(StandardCharsets.UTF_8)).toString().replace("-","");
        b.append("From: ").append(r.one("from")).append("\r\nTo: ").append(to).append("\r\nCall-ID: ").append(r.one("call-id")).append("\r\nCSeq: ").append(r.one("cseq")).append("\r\n");
        return b.append(extra).append("Content-Length: 0\r\n\r\n").toString();
    }
    void receive(WebSocket c,String wire){
        if("\r\n\r\n".equals(wire)){c.send("\r\n");return;}
        Grant g=peers.get(c);Map<String,Long> regs=registered.get(c);
        if(g==null||regs==null){c.close(1008,"SIP authentication required");return;}
        try{
            Request r=new Request(wire);String from=sipUser(r.one("from"));String to=sipUser(r.one("to"));
            if("ACK".equals(r.method))return;
            if(!g.owns(from)){c.send(response(r,403,"Forbidden",""));return;}
            switch(r.method){
                case "REGISTER":
                    if(!g.owns(to)){c.send(response(r,403,"Forbidden",""));return;}
                    int exp=expiry(r);String contact=r.one("contact");
                    if(contact.isEmpty()||r.headers.get("contact").size()!=1||contact.contains(",")){
                        c.send(response(r,400,"Bad Request",""));return;
                    }
                    if("*".equals(contact)&&exp!=0){c.send(response(r,400,"Bad Request",""));return;}
                    if(exp==0){regs.remove(from);c.send(response(r,200,"OK","Expires: 0\r\n"));log.accept("SIP account unregistered");return;}
                    if(!contact.startsWith("<sip:")&&!contact.startsWith("sip:")){c.send(response(r,400,"Bad Request",""));return;}
                    regs.put(from,androidFreeNow()+Math.min(REG_MS,exp*1000L));
                    String clean=contact.replaceAll("(?i);expires=[0-9]+","");
                    c.send(response(r,200,"OK","Contact: "+clean+";expires="+exp+"\r\nExpires: "+exp+"\r\n"));
                    log.accept(from.endsWith("~video")?"SIP video registration acknowledged (no media)":"SIP REGISTER acknowledged");return;
                case "OPTIONS":
                    c.send(response(r,200,"OK","Allow: REGISTER, OPTIONS, INVITE, ACK, CANCEL, BYE\r\n"));return;
                case "INVITE":
                    if(regs.getOrDefault(from,0L)<=androidFreeNow()){c.send(response(r,403,"Register First",""));return;}
                    log.accept("SIP INVITE received; media not implemented");
                    c.send(response(r,100,"Trying",""));
                    c.send(response(r,488,"Not Acceptable Here",""));return;
                case "CANCEL":case "BYE":
                    c.send(response(r,481,"Call/Transaction Does Not Exist",""));return;
                default:c.send(response(r,405,"Method Not Allowed","Allow: REGISTER, OPTIONS, INVITE, ACK, CANCEL, BYE\r\n"));
            }
        }catch(Exception e){log.accept("Malformed SIP request rejected");c.close(1008,"Invalid SIP request");}
    }
}
