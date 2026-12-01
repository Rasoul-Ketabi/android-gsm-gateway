package org.persisca.gsmgateway;

import org.json.*;
import java.util.*;
import java.util.regex.*;
import java.text.SimpleDateFormat;

/** Single-account text-only UC adapter. All carrier SMS are explicitly addressed. */
final class SmsProtocol {
    static final String BUDDY="sms-gateway", NAME="SIM SMS";
    static final class Command {
        final String number,text;
        Command(String n,String t){number=n;text=t;}
    }
    static String escape(String s){return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");}
    static String unescape(String s){
        Matcher m=Pattern.compile("&(?:amp|lt|gt|quot|apos|nbsp|#[0-9]{1,7}|#x[0-9a-fA-F]{1,6});").matcher(s);
        StringBuffer b=new StringBuffer();
        while(m.find()){
            String e=m.group(),v=e;
            switch(e){case "&amp;":v="&";break;case "&lt;":v="<";break;case "&gt;":v=">";break;case "&quot;":v="\"";break;case "&apos;":v="'";break;case "&nbsp;":v=" ";break;default:try{int cp=e.startsWith("&#x")?Integer.parseInt(e.substring(3,e.length()-1),16):Integer.parseInt(e.substring(2,e.length()-1));if(Character.isValidCodePoint(cp)&&cp!=0&&(cp<0xd800||cp>0xdfff))v=new String(Character.toChars(cp));}catch(Exception ignored){}}
            m.appendReplacement(b,Matcher.quoteReplacement(v));
        }m.appendTail(b);return b.toString();
    }
    static Command parse(String raw){
        String s=unescape(raw);if(s.length()>4000)throw new IllegalArgumentException("Text too long");
        // Explicit address in every message, not inferred from previous sender.
        Matcher m=Pattern.compile("^(\\+?[0-9]{7,15})\\s*(?::|\\r?\\n)\\s*([\\s\\S]+)$").matcher(s);
        if(!m.matches())throw new IllegalArgumentException("Use number: message");
        String text=m.group(2).trim();if(text.isEmpty()||text.length()>1200||text.indexOf('\0')>=0)throw new IllegalArgumentException("Invalid SMS length");
        return new Command(m.group(1),text);
    }
    static String address(String raw){
        String s=raw==null?"":raw.trim();String n=s.replaceAll("[\\s()\\-]","");
        StringBuilder b=new StringBuilder();for(int i=0;i<n.length();i++){char c=n.charAt(i);int d=Character.digit(c,10);b.append(d>=0?(char)('0'+d):c);}
        n=b.toString();if(n.startsWith("00")&&n.substring(2).matches("[1-9][0-9]{6,14}"))n="+"+n.substring(2);
        // Preserve the parsed address here; Iran-only identity mapping is separate.
        if(n.matches("\\+?[0-9]{1,15}"))return n;
        s=s.replaceAll("[\\p{Cntrl}]","").trim();if(s.isEmpty())return "Unknown";return s.length()>80?s.substring(0,80):s;
    }
    // Full-length Iranian mobile/fixed numbers only; do not infer other country codes.
    static String identity(String raw){
        String a=address(raw);
        if(a.matches("0[1-9][0-9]{9}"))return "+98"+a.substring(1);
        return a;
    }
    static String domesticAlias(String raw){String a=identity(raw);return a.matches("\\+98[1-9][0-9]{9}")?"0"+a.substring(3):a;}
    private static String legacyThread(String addr){String a=address(addr);return a.matches("\\+?[0-9]{1,15}")?"sms-num-"+a:"sms-"+Base64.getUrlEncoder().withoutPadding().encodeToString(a.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
    static String thread(String addr){return legacyThread(identity(addr));}
    static String peerAddress(String id){
        if(!id.startsWith("sms-")||id.length()>500||BUDDY.equals(id))throw new IllegalArgumentException("Invalid SMS thread");
        String a=id.startsWith("sms-num-")?id.substring(8):new String(Base64.getUrlDecoder().decode(id.substring(4)),java.nio.charset.StandardCharsets.UTF_8);
        if(!legacyThread(a).equals(id))throw new IllegalArgumentException("Invalid SMS thread");
        return identity(a);
    }
    // Numeric peer identifiers on the wire allow the stock iOS chat title and call action
    // to use a phone number. Keep old internal IDs accepted for cached clients.
    static String wirePeer(String peer){
        if(peer.startsWith("sms-num-")){String a=peerAddress(peer);if(a.matches("\\+?[0-9]{7,15}"))return a;}
        return peer;
    }
    static String internalPeer(String peer){
        if(peer.matches("\\+?[0-9]{7,15}"))return thread(peer);
        if(BUDDY.equals(peer))return peer;
        return thread(peerAddress(peer));
    }
    static Command direct(String destination,String encoded){
        String a=identity(destination),text=unescape(encoded);
        if(!a.matches("\\+?[0-9]{7,15}")||text.trim().isEmpty()||text.length()>1200||text.indexOf('\0')>=0)throw new IllegalArgumentException("Invalid SMS destination or text");
        return new Command(a,text);
    }
    static String time(long millis){SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.ROOT);f.setTimeZone(TimeZone.getTimeZone("UTC"));return f.format(new Date(millis));}
    static String id(long id,long ts){return id+"_"+time(ts).substring(0,7).replace("-","");}
    static JSONObject sender(String tenant,String id)throws JSONException{return new JSONObject().put("tenant",tenant).put("user_id",id);}
    static JSONObject incoming(SmsChat.Message m,String tenant)throws JSONException{return new JSONObject().put("sender",sender(tenant,wirePeer(m.peer))).put("ctype",1).put("text",escape(m.text)).put("action_id",m.id).put("sent_ltime",time(m.time)).put("sent_tstamp",m.time).put("tstamp",m.time).put("topic_id",wirePeer(m.peer));}
}
