package org.persisca.gsmgateway;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.java_websocket.WebSocket;

/** Bounded, authenticated SIP-over-WSS registrar lab. No PSTN/media forwarding. */
final class SipLab {
    private static final long REG_MS=3600000;
    private final SecureRandom random=new SecureRandom();
    private SipGrantCodec codec;
    synchronized boolean hasMainRegistration(){long now=androidFreeNow();for(Map.Entry<WebSocket,Map<String,Long>> e:registered.entrySet())if(e.getKey().isOpen())for(Map.Entry<String,Long> r:e.getValue().entrySet())if(!r.getKey().endsWith("~video")&&r.getValue()>now)return true;return false;}
    synchronized void configureGrantKey(byte[] key){codec=new SipGrantCodec(key);}
    private final Map<WebSocket,Grant> peers=new ConcurrentHashMap<>();
    private final Map<WebSocket,Map<String,Long>> registered=new ConcurrentHashMap<>();
    private final Consumer<String> log;
    private final Map<WebSocket,Map<String,String>> contacts=new ConcurrentHashMap<>();
    private final Map<WebSocket,Long> lastMainRegister=new HashMap<>();
    private LabMedia.Factory mediaFactory,gsmMedia;
    private GsmControl gsm;
    private Consumer<String> wakeFailure=pn->{};
    private Consumer<String> wakeRegistration=phone->{};
    private java.util.function.BiConsumer<String,Integer> wakeResponse=(pn,code)->{};
    synchronized void configureWakeEvidence(Consumer<String> registered,java.util.function.BiConsumer<String,Integer> response){wakeRegistration=registered;wakeResponse=response;}
    synchronized void configureWakeFailure(Consumer<String> callback){wakeFailure=callback;}
    private java.util.function.BiFunction<String,String,String> callerNames=(phone,caller)->caller;
    synchronized void configureCallerNames(java.util.function.BiFunction<String,String,String> resolver){callerNames=resolver;}
    synchronized void configureGsm(GsmControl g,LabMedia.Factory m){gsm=g;gsmMedia=m;}
    synchronized boolean labHangup(){return call!=null&&call.gsmId==null&&hangup();}
    synchronized void gsmState(String id,int state){
        if(state==3||state==2)abandonWake(id);
        Dialog d=call;if(d==null||!id.equals(d.gsmId))return;
        if(state==3){d.gsmEnded=true;hangup();return;}
        if(d.incoming&&state==1&&"gsm-dialing".equals(d.state)){d.socket.send(response(d.request,180,"Ringing",localContact()));return;}
        if(state==2){if(d.incoming&&"gsm-dialing".equals(d.state)){d.state="ringing";answer();}if(d.media!=null)d.media.cellularActive();}
    }
    synchronized boolean gsmIncoming(String id,String caller){return gsm!=null&&gsmMedia!=null&&dialInternal(id,GsmControl.ordinaryNumber(caller)?caller:"anonymous");}
    private String host="gateway.invalid";
    private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
    private Dialog call;
    private static final class PendingWake{final String gsmId,caller,phone,pnId,name;PendingWake(String g,String c,String p,String n,String d){gsmId=g;caller=c;phone=p;pnId=n;name=d;}}
    private PendingWake pendingWake;
    synchronized boolean beginWake(String id,String caller,String phone,String pnId){return beginWake(id,caller,phone,pnId,caller);}
    synchronized boolean beginWake(String id,String caller,String phone,String pnId,String name){if(call!=null||pendingWake!=null||gsm==null||gsmMedia==null)return false;PendingWake p=new PendingWake(id,caller,phone,pnId,name);pendingWake=p;timer.schedule(()->{synchronized(this){if(pendingWake==p){pendingWake=null;log.accept("LPC call wake expired without SIP registration");}}},30,TimeUnit.SECONDS);return true;}
    synchronized boolean wakeStillRelevant(String id,String pn){
        if(pendingWake!=null&&pendingWake.gsmId.equals(id)&&pendingWake.pnId.equals(pn))return true;
        return call!=null&&id.equals(call.gsmId)&&pn.equals(call.pnId)&&!call.gsmEnded&&!call.sipProgress&&!"cancelling".equals(call.state);
    }
    synchronized void tryWakeNow(String phone){resumeWake(phone);}
    synchronized void abandonWake(String id){if(pendingWake!=null&&pendingWake.gsmId.equals(id))pendingWake=null;}
    private void resumeWake(String phone){PendingWake p=pendingWake;if(p==null||!p.phone.equals(phone))return;if(dialInternal(p.gsmId,p.caller,p.phone,p.pnId,p.name)){pendingWake=null;log.accept("LPC call resumed after authenticated SIP registration");}}
    synchronized void configure(LabMedia.Factory f,String h){mediaFactory=f;host=h;}
    synchronized void shutdown(){pendingWake=null;finish();timer.shutdownNow();}
    int peerCount(){return peers.size();}
    private static final class Grant {
        final String phone;final long expires;
        Grant(String p,long e){phone=p;expires=e;}
        boolean owns(String p){return phone.equals(p)||(phone+"~video").equals(p);}
    }
    SipLab(Consumer<String> logger){log=logger;byte[] key=new byte[32];random.nextBytes(key);codec=new SipGrantCodec(key);}
    synchronized String issue(String phone){return codec.issue(phone,System.currentTimeMillis());}
    private static long androidFreeNow(){return System.nanoTime()/1000000L;}
    synchronized boolean open(WebSocket c,String token,String phone){
        if(token==null||phone==null||token.length()>128){log.accept("SIP auth rejected: missing or invalid fields");return false;}
        if(!codec.accepts(token,phone,System.currentTimeMillis())){log.accept("SIP auth rejected: invalid, expired or prior-version grant");return false;}
        Grant g=new Grant(phone,0);
        peers.put(c,g);registered.put(c,new ConcurrentHashMap<>());contacts.put(c,new ConcurrentHashMap<>());log.accept("SIP WSS transport authenticated");return true;
    }
    boolean has(WebSocket c){return peers.containsKey(c);}
    synchronized void close(WebSocket c){peers.remove(c);registered.remove(c);contacts.remove(c);lastMainRegister.remove(c);if(call!=null&&call.socket==c){log.accept("SIP call transport closed");finish();}}
    static final class Request {
        final String method,uri,body;final Map<String,List<String>> headers=new LinkedHashMap<>();
        Request(String wire){
            if(wire.length()>65536||wire.indexOf('\0')>=0)throw new IllegalArgumentException("size-or-nul");
            int end=wire.indexOf("\r\n\r\n");if(end<0)throw new IllegalArgumentException("header-terminator");
            String[] lines=wire.substring(0,end).split("\r\n",-1);
            String[] first=lines[0].split(" ",-1);
            if(first.length!=3||!"SIP/2.0".equals(first[2])||!first[0].matches("[A-Z]{3,20}")||!(first[1].startsWith("sip:")||("OPTIONS".equals(first[0])&&"*".equals(first[1]))))throw new IllegalArgumentException("request-line");
            method=first[0];uri=first[1];
            for(int i=1;i<lines.length;i++){
                int sep=lines[i].indexOf(':');if(sep<=0||lines[i].length()>8192||lines[i].startsWith(" ")||lines[i].startsWith("\t"))throw new IllegalArgumentException("header-format");
                String k=lines[i].substring(0,sep).trim().toLowerCase(Locale.ROOT);
                switch(k){case "v":k="via";break;case "f":k="from";break;case "t":k="to";break;case "i":k="call-id";break;case "m":k="contact";break;case "l":k="content-length";break;}
                if(!k.matches("[a-z0-9-]+"))throw new IllegalArgumentException("header-name");
                headers.computeIfAbsent(k,x->new ArrayList<>()).add(lines[i].substring(sep+1).trim());
            }
            for(String k:Arrays.asList("from","to","call-id","cseq"))if(headers.getOrDefault(k,Collections.emptyList()).size()!=1||one(k).isEmpty())throw new IllegalArgumentException("mandatory-header");
            if(one("via").isEmpty()||!one("cseq").matches("[0-9]+[ \\t]+"+method))throw new IllegalArgumentException("via-or-cseq");
            List<String> lengths=headers.getOrDefault("content-length",Collections.emptyList());
            body=wire.substring(end+4);int bytes=body.getBytes(StandardCharsets.UTF_8).length;
            if(lengths.size()>1||(lengths.isEmpty()?bytes!=0:Integer.parseInt(lengths.get(0))!=bytes))throw new IllegalArgumentException("body-length");
        }
        String one(String k){List<String> a=headers.get(k);return a==null||a.isEmpty()?"":a.get(0);}
    }
    static String sipUser(String value){
        int start=value.indexOf('<'),end=value.indexOf('>',start+1);
        String uri=start>=0&&end>start?value.substring(start+1,end):value;
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("(?i)sips?:([A-Za-z0-9._~+%-]+)@").matcher(uri);
        return m.find()?m.group(1):"";
    }
    static int expiry(Request r){
        String exp=r.one("expires");java.util.regex.Matcher m=java.util.regex.Pattern.compile("(?i);expires=([0-9]+)(?:;|$)").matcher(r.one("contact"));
        if(m.find())exp=m.group(1);
        if(exp.isEmpty())return 3600;
        int n=Integer.parseInt(exp);if(n<0)throw new IllegalArgumentException();return Math.min(n,3600);
    }
    static String response(Request r,int code,String reason,String extra){return response(r,code,reason,extra,"");}
    static String response(Request r,int code,String reason,String extra,String body){
        StringBuilder b=new StringBuilder("SIP/2.0 ").append(code).append(" ").append(reason).append("\r\n");
        for(String v:r.headers.get("via"))b.append("Via: ").append(v).append("\r\n");
        String to=r.one("to");if(code>100&&!to.toLowerCase(Locale.ROOT).contains(";tag="))to+=";tag="+UUID.nameUUIDFromBytes(r.one("call-id").getBytes(StandardCharsets.UTF_8)).toString().replace("-","");
        b.append("From: ").append(r.one("from")).append("\r\nTo: ").append(to).append("\r\nCall-ID: ").append(r.one("call-id")).append("\r\nCSeq: ").append(r.one("cseq")).append("\r\n");
        return b.append(extra).append(body.isEmpty()?"":"Content-Type: application/sdp\r\n").append("Content-Length: ").append(body.getBytes(StandardCharsets.UTF_8).length).append("\r\n\r\n").append(body).toString();
    }
    synchronized void receive(WebSocket c,String wire){
        if("\r\n\r\n".equals(wire)||"\n\n".equals(wire)){c.send("\r\n");return;}
        if("\r\n".equals(wire)||"\n".equals(wire)||wire.isEmpty())return;
        Grant g=peers.get(c);Map<String,Long> regs=registered.get(c);
        if(g==null||regs==null){c.close(1008,"SIP authentication required");return;}
        try{
            if(wire.startsWith("SIP/2.0 ")){receiveResponse(c,wire);return;}
            Request r=new Request(wire);String from=sipUser(r.one("from"));String to=sipUser(r.one("to"));
            if(!g.owns(from)){c.send(response(r,403,"Forbidden",""));return;}
            switch(r.method){
                case "ACK":if(matches(c,r)&&call.incoming&&call.state.equals("answered")){call.state="active";log.accept("SIP call ACK received");}return;
                case "REGISTER":
                    if(!g.owns(to)){c.send(response(r,403,"Forbidden",""));return;}
                    int exp=expiry(r);String contact=r.one("contact");
                    if(contact.isEmpty()||r.headers.get("contact").size()!=1||contact.contains(",")){
                        c.send(response(r,400,"Bad Request",""));return;
                    }
                    if("*".equals(contact)&&exp!=0){c.send(response(r,400,"Bad Request",""));return;}
                    if(exp==0){regs.remove(from);contacts.get(c).remove(from);c.send(response(r,200,"OK","Expires: 0\r\n"));log.accept("SIP account unregistered");return;}
                    if(!contact.startsWith("<sip:")&&!contact.startsWith("sip:")){c.send(response(r,400,"Bad Request",""));return;}
                    regs.put(from,androidFreeNow()+Math.min(REG_MS,exp*1000L));
                    String clean=contact.replaceAll("(?i);expires=[0-9]+","");
                    contacts.get(c).put(from,clean);if(!from.endsWith("~video"))lastMainRegister.put(c,androidFreeNow());
                    c.send(response(r,200,"OK","Contact: "+clean+";expires="+exp+"\r\nExpires: "+exp+"\r\n"));
                    log.accept(from.endsWith("~video")?"SIP video registration acknowledged (no media)":"SIP REGISTER acknowledged");if(!from.endsWith("~video")){wakeRegistration.accept(from);resumeWake(from);}return;
                case "OPTIONS":
                    c.send(response(r,200,"OK","Allow: REGISTER, OPTIONS, INVITE, ACK, CANCEL, BYE\r\n"));return;
                case "INVITE":
                    if(regs.getOrDefault(from,0L)<=androidFreeNow()){c.send(response(r,403,"Register First",""));return;}
                    incoming(c,r);return;
                case "CANCEL":
                    if(matches(c,r)&&call.incoming&&("ringing".equals(call.state)||"negotiating".equals(call.state)||"gsm-dialing".equals(call.state))){
                        c.send(response(r,200,"OK",""));c.send(response(call.request,487,"Request Terminated",""));finish();log.accept("SIP call cancelled");
                    }else c.send(response(r,481,"Call/Transaction Does Not Exist",""));return;
                case "BYE":
                    if(matches(c,r)&&("active".equals(call.state)||"answered".equals(call.state))){c.send(response(r,200,"OK",""));finish();log.accept("SIP call ended by iPhone");}
                    else c.send(response(r,481,"Call/Transaction Does Not Exist",""));return;
                default:c.send(response(r,405,"Method Not Allowed","Allow: REGISTER, OPTIONS, INVITE, ACK, CANCEL, BYE\r\n"));
            }
        }catch(Exception e){String reason=e.getMessage();if(!Arrays.asList("size-or-nul","header-terminator","request-line","header-format","header-name","mandatory-header","via-or-cseq","body-length").contains(reason))reason=e.getClass().getSimpleName();log.accept("Malformed SIP request rejected: "+reason);if(c.isOpen())c.close(1008,"Invalid SIP request");}
    }

    private static final class Dialog {
        final WebSocket socket;final boolean incoming; final String id;
        Request request;LabMedia media;String state,local,remote,target,branch,gsmId,pnId;boolean gsmEnded,gsmAnswered,rejectGsm,sipProgress;int cseq=1;
        Dialog(WebSocket s,boolean in,String i){socket=s;incoming=in;id=i;}
    }
    private boolean matches(WebSocket c,Request r){return call!=null&&call.socket==c&&call.id.equals(r.one("call-id"));}
    static boolean audioSdp(String s){
        return s!=null&&s.length()<48000&&s.contains("m=audio ")&&s.contains("a=fingerprint:")&&s.contains("a=ice-ufrag:")&&!s.contains("m=video ")&&!s.contains("m=application ");
    }
    private String tag(){return UUID.randomUUID().toString().replace("-","");}
    private String localContact(){return "Contact: <sip:1000@"+host+";transport=wss>\r\n";}
    private static String uri(String c){
        int begin=c.indexOf('<'),end=c.indexOf('>');
        String u=begin>=0&&end>begin?c.substring(begin+1,end):c.split(";",2)[0];
        if(!u.startsWith("sip:")||u.contains(" ")||u.contains("\r")||u.contains("\n"))throw new IllegalArgumentException();return u;
    }
    private void incoming(WebSocket c,Request r){
        String number=sipUser(r.uri);boolean real=!"1000".equals(number);
        if(real&&(gsm==null||gsmMedia==null||!GsmControl.ordinaryNumber(number))){c.send(response(r,404,"Number Not Enabled",""));return;}
        if(call!=null||pendingWake!=null){c.send(response(r,486,"Busy Here",""));return;}
        if(mediaFactory==null||!r.one("content-type").toLowerCase(Locale.ROOT).startsWith("application/sdp")||!audioSdp(r.body)||r.one("contact").isEmpty()){c.send(response(r,488,"Not Acceptable Here",""));return;}
        Dialog d=new Dialog(c,true,r.one("call-id"));d.request=r;d.state="ringing";d.remote=r.one("from");
        String to=r.one("to");d.local=to.toLowerCase(Locale.ROOT).contains(";tag=")?to:to+";tag="+UUID.nameUUIDFromBytes(d.id.getBytes(StandardCharsets.UTF_8)).toString().replace("-","");
        d.target=uri(r.one("contact"));call=d;
        c.send(response(r,100,"Trying",""));
        if(real){d.gsmId=tag();d.state="gsm-dialing";if(!gsm.place(d.gsmId,number)){d.gsmEnded=true;c.send(response(r,480,"Cellular Unavailable",""));finish();return;}log.accept("SIP cellular control request accepted");timer.schedule(()->{synchronized(this){if(call==d&&"gsm-dialing".equals(d.state)){d.socket.send(response(d.request,480,"Temporarily Unavailable",""));finish();}}},60,TimeUnit.SECONDS);return;}
        c.send(response(r,180,"Ringing",localContact()));
        log.accept("Incoming SIP lab call: tap ANSWER AUDIO CALL on Android");
        timer.schedule(()->{synchronized(this){if(call==d&&("ringing".equals(d.state)||"negotiating".equals(d.state))){d.socket.send(response(d.request,480,"Temporarily Unavailable",""));finish();}}},35,TimeUnit.SECONDS);
    }
    synchronized boolean answer(){
        Dialog d=call;if(d==null||!d.incoming||!"ringing".equals(d.state)||mediaFactory==null)return false;
        d.state="negotiating";
        try{d.media=(d.gsmId==null?mediaFactory:gsmMedia).create();d.media.answer(d.request.body,new LabMedia.Result(){
            public void ready(String sdp){synchronized(SipLab.this){if(call!=d)return;try{d.socket.send(response(d.request,200,"OK",localContact(),sdp));d.state="answered";log.accept("SIP 200 OK with WebRTC SDP sent");ackDeadline(d);}catch(Exception e){finish();}}}
            public void failed(){synchronized(SipLab.this){if(call==d){try{d.socket.send(response(d.request,488,"Media Failed",""));}finally{finish();}}}}
        });return true;}catch(Throwable e){try{d.socket.send(response(d.request,488,"Media Failed",""));}finally{finish();}return false;}
    }
    private void ackDeadline(Dialog d){timer.schedule(()->{synchronized(this){if(call==d&&"answered".equals(d.state)){log.accept("SIP ACK timeout");finish();}}},32,TimeUnit.SECONDS);}
    synchronized boolean dial(){return dialInternal(null,"1000");}
    private boolean dialInternal(String gsmId,String caller){return dialInternal(gsmId,caller,null,null,null);}
    private boolean dialInternal(String gsmId,String caller,String requiredPhone,String pnId,String name){
        if(call!=null||(pendingWake!=null&&pnId==null)||mediaFactory==null||(gsmId!=null&&gsmMedia==null))return false;
        WebSocket socket=null;String phone=null,contact=null;long newest=Long.MIN_VALUE;
        outer:for(Map.Entry<WebSocket,Map<String,Long>> e:registered.entrySet()){
            for(Map.Entry<String,Long> r:e.getValue().entrySet()){
                if(r.getKey().endsWith("~video")||(requiredPhone!=null&&!requiredPhone.equals(r.getKey()))||r.getValue()<=androidFreeNow()||!e.getKey().isOpen())continue;
                Map<String,String> cs=contacts.get(e.getKey());if(cs==null||cs.get(r.getKey())==null)continue;
                long stamp=lastMainRegister.getOrDefault(e.getKey(),0L);if(socket==null||stamp>newest){socket=e.getKey();phone=r.getKey();contact=cs.get(phone);newest=stamp;}
            }
        }
        if(socket==null)return false;
        Dialog d=new Dialog(socket,false,tag()+"@"+host);d.state="preparing";d.gsmId=gsmId;d.pnId=pnId;d.local=(gsmId==null?"":ContactIdentity.sipDisplay(name==null?callerNames.apply(phone,caller):name,caller))+"<sip:"+caller+"@"+host+">;tag="+tag();d.remote="<sip:"+phone+"@"+host+">";d.target=uri(contact);d.branch="z9hG4bK"+tag();call=d;
        try{d.media=(d.gsmId==null?mediaFactory:gsmMedia).create();d.media.offer(new LabMedia.Result(){
            public void ready(String sdp){synchronized(SipLab.this){if(call!=d)return;try{d.socket.send(wire(d,"INVITE",d.cseq,d.branch,sdp));d.state="calling";
                if(d.pnId!=null)timer.schedule(()->{synchronized(SipLab.this){if(call==d&&"calling".equals(d.state)&&!d.sipProgress){log.accept("SIP wake INVITE no response after 15s");wakeFailure.accept(d.pnId);}}},15,TimeUnit.SECONDS);
                log.accept(d.gsmId==null?"SIP outgoing INVITE sent to foreground iPhone":"Cellular ringing mirrored to registered iPhone");timer.schedule(()->{synchronized(SipLab.this){if(call==d&&"calling".equals(d.state)){hangup();}}},35,TimeUnit.SECONDS);}catch(Exception e){finish();}}}
            public void failed(){synchronized(SipLab.this){if(call==d)finish();}}
        });return true;}catch(Throwable e){finish();return false;}
    }
    private String wire(Dialog d,String method,int seq,String branch,String sdp){
        return method+" "+d.target+" SIP/2.0\r\nVia: SIP/2.0/WSS "+host+";branch="+branch+"\r\nMax-Forwards: 70\r\nFrom: "+d.local+"\r\nTo: "+d.remote+"\r\nCall-ID: "+d.id+"\r\nCSeq: "+seq+" "+method+"\r\n"+localContact()+("INVITE".equals(method)&&d.pnId!=null?"X-PN-ID: "+d.pnId+"\r\n":"")+(sdp.isEmpty()?"":"Content-Type: application/sdp\r\n")+"Content-Length: "+sdp.getBytes(StandardCharsets.UTF_8).length+"\r\n\r\n"+sdp;
    }
    private void receiveResponse(WebSocket c,String raw){
        Dialog d=call;if(d==null||d.incoming||d.socket!=c)return;
        int end=raw.indexOf("\r\n");if(end<0)return;
        String[] status=raw.substring(0,end).split(" ",3);if(status.length<2)return;
        int code=Integer.parseInt(status[1]);
        if(!raw.matches("(?s).*\\r\\n(?i:CSeq):\\s*[0-9]+ INVITE\\r\\n.*"))return;
        Request r=new Request("INVITE sip:1000@"+host+" SIP/2.0"+raw.substring(end));
        if(!d.id.equals(r.one("call-id")))return;
        d.sipProgress=true;if(d.pnId!=null)wakeResponse.accept(d.pnId,code);
        if(code<200){log.accept("SIP outgoing response: "+code);return;}
        log.accept("SIP outgoing final response: "+code);
        d.remote=r.one("to");
        if(code>=300){c.send(wire(d,"ACK",d.cseq,d.branch,""));log.accept("SIP outgoing rejected: "+code);if(d.gsmId!=null&&(code==486||code==603))d.rejectGsm=true;finish();return;}
        if(!r.one("contact").isEmpty())d.target=uri(r.one("contact"));
        c.send(wire(d,"ACK",d.cseq,"z9hG4bK"+tag(),""));
        if("active".equals(d.state)||"negotiating".equals(d.state))return;
        if("cancelling".equals(d.state)){c.send(wire(d,"BYE",++d.cseq,"z9hG4bK"+tag(),""));finish();return;}
        if(!audioSdp(r.body)){c.send(wire(d,"BYE",++d.cseq,"z9hG4bK"+tag(),""));finish();return;}
        d.state="negotiating";d.media.remoteAnswer(r.body,new LabMedia.Result(){
            public void ready(String s){synchronized(SipLab.this){if(call==d){d.state="active";if(d.gsmId!=null){d.gsmAnswered=true;gsm.answer(d.gsmId);}log.accept("SIP outgoing call established");}}}
            public void failed(){synchronized(SipLab.this){if(call==d){c.send(wire(d,"BYE",++d.cseq,"z9hG4bK"+tag(),""));finish();}}}
        });
    }
    synchronized boolean hangup(){
        Dialog d=call;if(d==null)return false;
        try{
            if(d.incoming&&("ringing".equals(d.state)||"negotiating".equals(d.state)||"gsm-dialing".equals(d.state)))d.socket.send(response(d.request,486,"Busy Here",""));
            else if(!d.incoming&&"calling".equals(d.state)){
                d.socket.send(wire(d,"CANCEL",d.cseq,d.branch,""));d.state="cancelling";
                timer.schedule(()->{synchronized(this){if(call==d)finish();}},10,TimeUnit.SECONDS);return true;
            }else if("active".equals(d.state)||"answered".equals(d.state)||(!d.incoming&&"negotiating".equals(d.state)))d.socket.send(wire(d,"BYE",++d.cseq,"z9hG4bK"+tag(),""));
        }finally{if(!"cancelling".equals(d.state)){log.accept("SIP local hangup/reject");finish();}}
        return true;
    }
    private void finish(){Dialog d=call;call=null;if(d==null)return;if(d.media!=null)d.media.close();if(d.gsmId!=null&&!d.gsmEnded&&gsm!=null&&(d.incoming||d.gsmAnswered||d.rejectGsm))gsm.end(d.gsmId,d.rejectGsm);}
}
