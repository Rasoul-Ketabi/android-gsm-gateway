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
    static String time(long millis){SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.ROOT);f.setTimeZone(TimeZone.getTimeZone("UTC"));return f.format(new Date(millis));}
    static String id(long id,long ts){return id+"_"+time(ts).substring(0,7).replace("-","");}
    static JSONObject sender(String tenant,String id)throws JSONException{return new JSONObject().put("tenant",tenant).put("user_id",id);}
    static JSONObject incoming(SmsChat.Message m,String tenant)throws JSONException{return new JSONObject().put("sender",sender(tenant,BUDDY)).put("ctype",1).put("text",escape(m.text)).put("action_id",m.id).put("sent_ltime",time(m.time)).put("sent_tstamp",m.time).put("tstamp",m.time).put("topic_id","sms");}
}
