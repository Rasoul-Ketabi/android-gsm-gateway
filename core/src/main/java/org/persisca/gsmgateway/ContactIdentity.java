package org.persisca.gsmgateway;

import java.util.*;

/** One local contact-name policy. Never changes the transport address or message ID. */
final class ContactIdentity {
    private final PrivatePhonebook book;
    ContactIdentity(PrivatePhonebook book){this.book=book;}
    Map<String,String> names(String tenant)throws Exception{return book==null?Collections.emptyMap():book.names(tenant);}
    static String cleanName(String name){
        if(name==null)return "";
        StringBuilder out=new StringBuilder();
        name.codePoints().limit(150).forEach(cp->{
            // Preserve Persian ZWNJ but remove control characters, line separators and bidi overrides.
            if(cp==0x200c||(!Character.isISOControl(cp)&&Character.getType(cp)!=Character.FORMAT&&Character.getType(cp)!=Character.LINE_SEPARATOR&&Character.getType(cp)!=Character.PARAGRAPH_SEPARATOR))out.appendCodePoint(cp);
        });
        return out.toString().trim();
    }
    static String display(Map<String,String> names,String address){
        String canonical=SmsProtocol.identity(address);
        String name=cleanName(names.get(canonical));
        return name.isEmpty()?address:name;
    }
    String display(String tenant,String address){
        try{return display(names(tenant),address);}catch(Exception e){return address;}
    }
    String callName(String tenant,String caller){
        if(!GsmControl.ordinaryNumber(caller))return "anonymous";
        return display(tenant,caller);
    }
    static String callerNumber(String raw){
        String normalized=SmsProtocol.address(raw);
        return GsmControl.ordinaryNumber(normalized)?normalized:"anonymous";
    }
    static String tenantForPhone(String phone,String user){
        if(phone==null||user==null)return null;
        for(int i=1;i<=4;i++){
            String suffix="_"+user+"_phone"+i+"_webphone";
            if(phone.endsWith(suffix)){
                String t=phone.substring(0,phone.length()-suffix.length());
                if(t.matches("[A-Za-z0-9._-]{0,64}"))return t;
            }
        }
        return null;
    }
    static String sipDisplay(String name,String caller){
        String safe=cleanName(name);
        if(safe.isEmpty()||safe.equals(caller)||"anonymous".equals(caller))return "";
        // RFC 3261 quoted display name; remove URI delimiters, escape quote and backslash.
        safe=safe.replace('<',' ').replace('>',' ').trim();
        if(safe.isEmpty())return "";
        return "\""+safe.replace("\\","\\\\").replace("\"","\\\"")+"\" ";
    }
    static String smsNoticeName(ContactIdentity resolver,String tenant,String address,boolean preview){
        return preview?resolver.display(tenant,address):"SIM SMS";
    }
}
