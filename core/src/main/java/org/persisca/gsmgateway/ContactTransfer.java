package org.persisca.gsmgateway;

import java.io.*;
import java.nio.charset.*;
import java.util.*;
import org.json.*;

/** Bounded, offline name/telephone vCard transfer. Never executes embedded content. */
final class ContactTransfer {
    static final int MAX_FILE=16_000_000;
    static final class Contact{
        final String name,source;final List<String> numbers;final String photo;
        Contact(String name,Collection<String> raw,String source){this(name,raw,source,"");}
        Contact(String name,Collection<String> raw,String source,String photo){
            this.photo=photo!=null&&photo.length()<=11000&&photo.matches("[A-Za-z0-9+/=]*")?photo:"";
            LinkedHashSet<String> unique=new LinkedHashSet<>();
            for(String s:raw){String n=SmsProtocol.identity(s);if(n.matches("\\+?[0-9]{7,15}"))unique.add(n);}
            if(unique.size()>103)throw new IllegalArgumentException("Too many phone numbers");
            numbers=new ArrayList<>(unique);String v=name==null?"":name.replaceAll("[\\p{Cntrl}]"," ").trim();
            if(v.length()>150)throw new IllegalArgumentException("Contact name too long");
            this.name=v.isEmpty()?(numbers.isEmpty()?"Unnamed":numbers.get(0)):v;
            this.source=source==null?"":source;
        }
    }
    static List<Contact> read(InputStream input)throws Exception{
        ByteArrayOutputStream data=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;
        while((n=input.read(b))!=-1){if(data.size()+n>MAX_FILE)throw new IOException("VCF too large");data.write(b,0,n);}
        String raw=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(data.toByteArray())).toString();
        if(raw.startsWith("\uFEFF"))raw=raw.substring(1);
        List<String> lines=new ArrayList<>();StringBuilder line=null;
        for(String s:raw.split("\\r\\n|\\n|\\r",-1)){
            if(line!=null&&line.substring(0,Math.min(256,line.length())).toUpperCase(Locale.ROOT).contains("ENCODING=QUOTED-PRINTABLE")&&line.length()>0&&line.charAt(line.length()-1)=='='){
                line.setLength(line.length()-1);line.append(s.startsWith(" ")||s.startsWith("\t")?s.substring(1):s);
            }else if(line!=null&&(s.startsWith(" ")||s.startsWith("\t")))line.append(s.substring(1));
            else{if(line!=null)lines.add(line.toString());line=new StringBuilder(s);}
            if(line.length()>MAX_FILE)throw new IOException("VCF line too large");
        }
        if(line!=null)lines.add(line.toString());
        List<Contact> out=new ArrayList<>();boolean inside=false;String name="",fallback="";List<String> phones=new ArrayList<>();
        for(String s:lines){
            if(s.equalsIgnoreCase("BEGIN:VCARD")){if(inside)throw new IOException("Nested vCard");inside=true;name="";fallback="";phones=new ArrayList<>();continue;}
            if(s.equalsIgnoreCase("END:VCARD")){
                if(!inside)throw new IOException("Invalid vCard");
                if(out.size()>=PrivatePhonebook.MAX_CONTACTS)throw new IOException("Too many contacts");
                out.add(new Contact(name.isEmpty()?fallback:name,phones,""));inside=false;continue;
            }
            if(!inside)continue;int colon=s.indexOf(':');if(colon<0)continue;
            String header=s.substring(0,colon).toUpperCase(Locale.ROOT),value=s.substring(colon+1);
            String key=header.split(";",2)[0];int dot=key.lastIndexOf('.');if(dot>=0)key=key.substring(dot+1);
            if(!Arrays.asList("FN","N","TEL").contains(key))continue;
            if(header.contains("ENCODING=QUOTED-PRINTABLE"))value=quoted(value,header);
            if(header.contains("ENCODING=BASE64")||header.contains("ENCODING=B;")||header.endsWith("ENCODING=B"))throw new IOException("Unsupported encoded name/number");
            if(key.equals("FN"))name=unescape(value);
            else if(key.equals("N"))fallback=unescape(value.replace(';',' ')).replaceAll("\\s+"," ").trim();
            else{value=unescape(value);if(value.regionMatches(true,0,"tel:",0,4))value=value.substring(4);if(!value.contains(";"))phones.add(value);if(phones.size()>200)throw new IOException("Too many phone fields");}
        }
        if(inside||out.isEmpty())throw new IOException("Incomplete or empty VCF");return out;
    }
    private static String quoted(String value,String header)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(int i=0;i<value.length();i++){
            char ch=value.charAt(i);
            if(ch=='='){if(i+2>=value.length())throw new IOException("Invalid quoted printable");int x=Character.digit(value.charAt(++i),16),y=Character.digit(value.charAt(++i),16);if(x<0||y<0)throw new IOException("Invalid quoted printable");out.write(x*16+y);}
            else if(ch<=127)out.write(ch);else{byte[] b=String.valueOf(ch).getBytes(StandardCharsets.UTF_8);out.write(b,0,b.length);}
        }
        Charset charset=StandardCharsets.UTF_8;int pos=header.indexOf("CHARSET=");
        if(pos>=0)try{charset=Charset.forName(header.substring(pos+8).split(";",2)[0].replace("\"",""));}catch(Exception e){throw new IOException("Unsupported charset");}
        return new String(out.toByteArray(),charset);
    }
    private static String unescape(String s){
        StringBuilder b=new StringBuilder();for(int i=0;i<s.length();i++){char c=s.charAt(i);if(c=='\\'&&i+1<s.length()){char next=s.charAt(++i);b.append(next=='n'||next=='N'?'\n':next);}else b.append(c);}return b.toString();
    }
    private static String escape(String s){return s.replace("\\","\\\\").replace("\r","").replace("\n","\\n").replace(";","\\;").replace(",","\\,");}
    static void write(JSONArray contacts,OutputStream output)throws Exception{
        Writer w=new OutputStreamWriter(output,StandardCharsets.UTF_8);
        for(int i=0;i<contacts.length();i++){
            JSONObject o=contacts.getJSONObject(i);String name=escape(o.getString("display_name"));
            w.write("BEGIN:VCARD\r\nVERSION:3.0\r\n");fold(w,"FN:"+name);fold(w,"N:"+name+";;;;");
            for(String number:PrivatePhonebook.numbers(o.getJSONObject("info")))fold(w,"TEL:"+number);
            w.write("END:VCARD\r\n");
        }w.flush();
    }
    private static void fold(Writer w,String s)throws IOException{
        int bytes=0;for(int i=0;i<s.length();){int cp=s.codePointAt(i);String x=new String(Character.toChars(cp));int n=x.getBytes(StandardCharsets.UTF_8).length;if(bytes+n>75){w.write("\r\n ");bytes=1;}w.write(x);bytes+=n;i+=Character.charCount(cp);}w.write("\r\n");
    }
}
