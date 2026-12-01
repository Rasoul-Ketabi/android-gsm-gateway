package org.persisca.gsmgateway;

import java.util.*;
import org.json.*;

/** Single authenticated user's private phonebook. Tenant is supplied by the PAL session, never by RPC. */
final class PrivatePhonebook {
    interface Storage {String load(String tenant)throws Exception;void save(String tenant,String data)throws Exception;}
    private final String user;
    private final Storage storage;
    PrivatePhonebook(String user,Storage storage){this.user=user;this.storage=storage;}
    private JSONArray load(String tenant)throws Exception{return new JSONArray(storage.load(tenant));}
    private static String text(String s,int max){if(s.length()>max||s.indexOf('\0')>=0)throw new IllegalArgumentException("Invalid field");return s.trim();}
    private static JSONObject obj(Object... pairs)throws JSONException{JSONObject o=new JSONObject();for(int i=0;i<pairs.length;i+=2)o.put((String)pairs[i],pairs[i+1]);return o;}
    private static JSONObject find(JSONArray list,String id)throws JSONException{for(int i=0;i<list.length();i++){JSONObject o=list.getJSONObject(i);if(id.equals(o.getString("aid")))return o;}return null;}
    synchronized JSONArray books(String tenant)throws Exception{
        LinkedHashSet<String> names=new LinkedHashSet<>();names.add("Personal");
        JSONArray a=load(tenant);for(int i=0;i<a.length();i++)names.add(a.getJSONObject(i).getString("phonebook"));
        JSONArray out=new JSONArray();for(String n:names)out.put(obj("phonebook",n,"shared",false,"user",user));return out;
    }
    private static final String[] PHONE_FIELDS={"$tel_mobile","$tel_home","$tel_work"};
    private static boolean phoneMatches(String field,String search){
        String n=SmsProtocol.identity(field),s=SmsProtocol.identity(search);
        return n.matches("\\+?[0-9]{7,15}")&&n.equals(s);
    }
    synchronized Map<String,String> names(String tenant)throws Exception{
        Map<String,String> out=new LinkedHashMap<>();JSONArray a=load(tenant);
        for(int i=0;i<a.length();i++){
            JSONObject o=a.getJSONObject(i),info=o.getJSONObject("info");String name=o.getString("display_name");
            for(String field:PHONE_FIELDS){
                String n=SmsProtocol.identity(info.optString(field,""));
                if(n.matches("\\+?[0-9]{7,15}"))out.putIfAbsent(n,name);
            }
        }return out;
    }
    synchronized JSONArray list(String tenant,JSONObject p)throws Exception{
        JSONArray a=load(tenant),out=new JSONArray();String search=text(p.optString("search_text",""),100).toLowerCase(Locale.ROOT),book=text(p.optString("phonebook",""),100);
        int offset=Math.max(0,p.optInt("offset",0)),limit=Math.max(1,Math.min(50,p.optInt("limit",20))),seen=0;
        for(int i=0;i<a.length()&&out.length()<limit;i++){
            JSONObject o=a.getJSONObject(i),info=o.getJSONObject("info");
            if(!book.isEmpty()&&!book.equals(o.getString("phonebook")))continue;
            boolean matches=o.getString("display_name").toLowerCase(Locale.ROOT).contains(search);
            for(Iterator<String> it=info.keys();it.hasNext()&&!matches;){String field=it.next();String value=info.optString(field);matches=value.toLowerCase(Locale.ROOT).contains(search)||(Arrays.asList(PHONE_FIELDS).contains(field)&&phoneMatches(value,search));}
            if(!matches||seen++<offset)continue;
            out.put(obj("aid",o.getString("aid"),"display_name",o.getString("display_name"),"phonebook",o.getString("phonebook"),"user",user,"shared",false));
        }return out;
    }
    synchronized JSONObject get(String tenant,JSONObject p)throws Exception{
        JSONObject o=find(load(tenant),p.optString("aid",""));if(o==null)throw new IllegalArgumentException("Unknown contact");return o;
    }
    synchronized JSONObject set(String tenant,JSONObject p)throws Exception{
        if(!"false".equalsIgnoreCase(p.optString("shared","false")))throw new SecurityException("Private only");
        JSONArray a=load(tenant);String id=p.isNull("aid")?"":text(p.optString("aid",""),64);
        JSONObject old=id.isEmpty()?null:find(a,id);
        if(!id.isEmpty()&&old==null)throw new SecurityException("Unknown contact");
        if(old==null&&a.length()>=200)throw new IllegalStateException("Phonebook full");
        if(id.isEmpty())id=UUID.randomUUID().toString();
        String book=text(p.optString("phonebook","Personal"),100);if(book.isEmpty())book="Personal";
        JSONObject input=p.optJSONObject("info"),info=new JSONObject();if(input==null||input.length()>32)throw new IllegalArgumentException("Invalid contact");
        for(Iterator<String> it=input.keys();it.hasNext();){String k=it.next();if(k.length()>64||k.isEmpty()||k.indexOf('\0')>=0||Arrays.asList("__proto__","prototype","constructor").contains(k))throw new IllegalArgumentException("Invalid field");Object v=input.opt(k);if(!(v instanceof String))throw new IllegalArgumentException("Invalid value");info.put(k,text((String)v,200));}
        String name=text(p.optString("display_name",""),150);if(name.isEmpty())name=info.optString("$tel_mobile",info.optString("$tel_home",info.optString("$tel_work","")));if(name.isEmpty())throw new IllegalArgumentException("Name required");
        JSONObject o=obj("aid",id,"phonebook",book,"display_name",name,"user",user,"shared",false,"info",info);
        if(old==null)a.put(o);else for(int i=0;i<a.length();i++)if(id.equals(a.getJSONObject(i).getString("aid"))){a.put(i,o);break;}
        String data=a.toString();if(data.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>512000)throw new IllegalStateException("Phonebook full");
        storage.save(tenant,data);return o;
    }
    synchronized JSONObject delete(String tenant,JSONObject p)throws Exception{
        JSONArray ids=p.optJSONArray("aid");if(ids==null||ids.length()>200)throw new IllegalArgumentException("Invalid contacts");
        JSONArray a=load(tenant),out=new JSONArray(),done=new JSONArray();Set<String> wanted=new HashSet<>();
        for(int i=0;i<ids.length();i++)wanted.add(ids.getString(i));
        for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);String id=o.getString("aid");if(wanted.contains(id))done.put(id);else out.put(o);}
        storage.save(tenant,out.toString());return obj("succeeded",done);
    }
}
