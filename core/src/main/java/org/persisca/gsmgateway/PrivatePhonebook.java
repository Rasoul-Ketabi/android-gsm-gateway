package org.persisca.gsmgateway;

import java.util.*;
import org.json.*;

/** Single authenticated user's private phonebook. Tenant is supplied by the PAL session, never by RPC. */
final class PrivatePhonebook {
    interface Storage {String load(String tenant)throws Exception;void save(String tenant,String data)throws Exception;}
    private final String user;
    private final Storage storage;
    PrivatePhonebook(String user,Storage storage){this.user=user;this.storage=storage;}
    static final int MAX_CONTACTS=10000,MAX_BYTES=16_000_000;
    private String cachedTenant;private JSONArray cached;private Map<String,String> cachedNames,cachedPhotos;
    private JSONArray load(String tenant)throws Exception{
        if(cached==null||!tenant.equals(cachedTenant)){cached=new JSONArray(storage.load(tenant));cachedTenant=tenant;cachedNames=null;cachedPhotos=null;}
        return cached;
    }
    private JSONArray copy(String tenant)throws Exception{return new JSONArray(load(tenant).toString());}
    private void save(String tenant,JSONArray a)throws Exception{
        if(a.length()>MAX_CONTACTS)throw new IllegalStateException("Phonebook full");
        String data=a.toString();if(data.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>MAX_BYTES)throw new IllegalStateException("Phonebook full");
        storage.save(tenant,data);cached=a;cachedTenant=tenant;cachedNames=null;cachedPhotos=null;
    }
    static boolean phoneField(String k){return Arrays.asList(PHONE_FIELDS).contains(k)||k.matches("\\$tel_extra_[0-9]{1,3}");}
    static List<String> numbers(JSONObject info){
        LinkedHashSet<String> out=new LinkedHashSet<>();
        for(Iterator<String> it=info.keys();it.hasNext();){String k=it.next();if(!phoneField(k))continue;String n=SmsProtocol.identity(info.optString(k));if(n.matches("\\+?[0-9]{7,15}"))out.add(n);}
        return new ArrayList<>(out);
    }
    synchronized int count(String tenant)throws Exception{return load(tenant).length();}
    synchronized JSONArray snapshot(String tenant)throws Exception{return copy(tenant);}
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
        JSONArray a=load(tenant);if(cachedNames!=null)return cachedNames;
        Map<String,String> out=new LinkedHashMap<>();Set<String> ambiguous=new HashSet<>();
        for(int i=0;i<a.length();i++){
            JSONObject o=a.getJSONObject(i),info=o.getJSONObject("info");String name=o.getString("display_name");
            for(String n:numbers(info)){String old=out.putIfAbsent(n,name);if(old!=null&&!old.equals(name))ambiguous.add(n);}
        }for(String n:ambiguous)out.remove(n);cachedNames=Collections.unmodifiableMap(out);return cachedNames;
    }
    synchronized String photo(String tenant,String number)throws Exception{
        JSONArray a=load(tenant);
        if(cachedPhotos==null){Map<String,String> out=new HashMap<>();for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);String photo=o.optString("avatar_photo","");for(String n:numbers(o.getJSONObject("info")))out.putIfAbsent(n,photo);}cachedPhotos=out;}
        return cachedPhotos.getOrDefault(SmsProtocol.identity(number),"");
    }
    synchronized int clearPhotos(String tenant)throws Exception{
        JSONArray a=copy(tenant);int n=0;for(int i=0;i<a.length();i++)if(a.getJSONObject(i).remove("avatar_photo")!=null)n++;
        if(n>0)save(tenant,a);return n;
    }
    synchronized JSONArray list(String tenant,JSONObject p)throws Exception{
        JSONArray a=load(tenant),out=new JSONArray();String search=text(p.optString("search_text",""),100).toLowerCase(Locale.ROOT),book=text(p.optString("phonebook",""),100);
        int offset=Math.max(0,p.optInt("offset",0)),limit=Math.max(1,Math.min(50,p.optInt("limit",20))),seen=0;
        for(int i=0;i<a.length()&&out.length()<limit;i++){
            JSONObject o=a.getJSONObject(i),info=o.getJSONObject("info");
            if(!book.isEmpty()&&!book.equals(o.getString("phonebook")))continue;
            boolean matches=o.getString("display_name").toLowerCase(Locale.ROOT).contains(search);
            for(Iterator<String> it=info.keys();it.hasNext()&&!matches;){String field=it.next();String value=info.optString(field);matches=value.toLowerCase(Locale.ROOT).contains(search)||(phoneField(field)&&phoneMatches(value,search));}
            if(!matches||seen++<offset)continue;
            out.put(obj("aid",o.getString("aid"),"display_name",o.getString("display_name"),"phonebook",o.getString("phonebook"),"user",user,"shared",false));
        }return out;
    }
    synchronized JSONObject get(String tenant,JSONObject p)throws Exception{
        JSONObject o=find(load(tenant),p.optString("aid",""));if(o==null)throw new IllegalArgumentException("Unknown contact");return publicContact(o);
    }
    private static JSONObject publicContact(JSONObject o)throws JSONException{JSONObject p=new JSONObject(o.toString());p.remove("source_key");p.remove("avatar_photo");return p;}
    synchronized JSONObject set(String tenant,JSONObject p)throws Exception{
        if(!"false".equalsIgnoreCase(p.optString("shared","false")))throw new SecurityException("Private only");
        JSONArray a=copy(tenant);String id=p.isNull("aid")?"":text(p.optString("aid",""),64);
        JSONObject old=id.isEmpty()?null:find(a,id);
        if(!id.isEmpty()&&old==null)throw new SecurityException("Unknown contact");
        if(old==null&&a.length()>=MAX_CONTACTS)throw new IllegalStateException("Phonebook full");
        if(id.isEmpty())id=UUID.randomUUID().toString();
        String book=text(p.optString("phonebook","Personal"),100);if(book.isEmpty())book="Personal";
        JSONObject input=p.optJSONObject("info"),info=new JSONObject();if(input==null||input.length()>128)throw new IllegalArgumentException("Invalid contact");
        for(Iterator<String> it=input.keys();it.hasNext();){String k=it.next();if(k.length()>64||k.isEmpty()||k.indexOf('\0')>=0||Arrays.asList("__proto__","prototype","constructor").contains(k))throw new IllegalArgumentException("Invalid field");Object v=input.opt(k);if(!(v instanceof String))throw new IllegalArgumentException("Invalid value");info.put(k,text((String)v,200));}
        String name=text(p.optString("display_name",""),150);if(name.isEmpty())name=info.optString("$tel_mobile",info.optString("$tel_home",info.optString("$tel_work","")));if(name.isEmpty())throw new IllegalArgumentException("Name required");
        // The stock client can only edit three standard phone fields; retain extra numbers.
        if(old!=null){JSONObject prior=old.getJSONObject("info");for(Iterator<String> it=prior.keys();it.hasNext();){String k=it.next();if(k.startsWith("$tel_extra_")&&!info.has(k))info.put(k,prior.getString(k));}}
        if(info.length()>128)throw new IllegalArgumentException("Too many contact fields");
        JSONObject o=obj("aid",id,"phonebook",book,"display_name",name,"user",user,"shared",false,"info",info);
        if(old!=null&&old.has("avatar_photo"))o.put("avatar_photo",old.getString("avatar_photo"));
        if(old==null)a.put(o);else for(int i=0;i<a.length();i++)if(id.equals(a.getJSONObject(i).getString("aid"))){a.put(i,o);break;}
        save(tenant,a);return publicContact(o);
    }
    static final class ImportResult{int added,merged,skipped,updated,photos,photosSkipped;boolean changed(){return added+merged+updated+photos>0;}}
    synchronized ImportResult importContacts(String tenant,List<ContactTransfer.Contact> contacts,boolean merge)throws Exception{
        JSONArray a=copy(tenant);Map<String,Set<JSONObject>> byNumber=new HashMap<>();Map<String,JSONObject> bySource=new HashMap<>();
        for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);for(String n:numbers(o.getJSONObject("info")))byNumber.computeIfAbsent(n,k->new LinkedHashSet<>()).add(o);String k=o.optString("source_key");if(!k.isEmpty())bySource.put(k,o);}
        ImportResult result=new ImportResult();int photoBytes=0;
        for(int i=0;i<a.length();i++)photoBytes+=a.getJSONObject(i).optString("avatar_photo","").length();
        for(ContactTransfer.Contact c:contacts){
            if(c.numbers.isEmpty()){result.skipped++;continue;}
            LinkedHashSet<JSONObject> matches=new LinkedHashSet<>();for(String n:c.numbers)if(byNumber.containsKey(n))matches.addAll(byNumber.get(n));
            JSONObject own=c.source.isEmpty()?null:bySource.get(c.source);
            if(own!=null)matches.add(own);
            if(matches.size()>1){result.skipped++;continue;} // ambiguous ownership: never merge two existing people
            if(matches.isEmpty()){
                if(a.length()>=MAX_CONTACTS)throw new IllegalStateException("Phonebook full");
                JSONObject info=new JSONObject().put("$firstname",c.name);addNumbers(info,c.numbers);
                JSONObject o=obj("aid",UUID.randomUUID().toString(),"phonebook","Personal","display_name",c.name,"user",user,"shared",false,"info",info);
                if(!c.source.isEmpty()){o.put("source_key",c.source);bySource.put(c.source,o);}
                if(!c.photo.isEmpty()){if(photoBytes+c.photo.length()<=2_000_000){o.put("avatar_photo",c.photo);photoBytes+=c.photo.length();result.photos++;}else result.photosSkipped++;}
                a.put(o);for(String n:c.numbers)byNumber.computeIfAbsent(n,k->new LinkedHashSet<>()).add(o);result.added++;continue;
            }
            if(!merge){result.skipped++;continue;}
            JSONObject o=matches.iterator().next(),info=o.getJSONObject("info");int before=numbers(info).size();
            addNumbers(info,c.numbers);
            boolean more=numbers(info).size()>before,renamed=own==o&&!c.name.equals(o.getString("display_name"));
            if(renamed){o.put("display_name",c.name);info.put("$firstname",c.name);info.remove("$lastname");}
            for(String n:numbers(info))byNumber.computeIfAbsent(n,k->new LinkedHashSet<>()).add(o);
            boolean photoChanged=false;
            String prior=o.optString("avatar_photo","");
            if(!c.photo.isEmpty()&&!c.photo.equals(prior)&&(prior.isEmpty()||own==o)){
                int size=photoBytes-prior.length()+c.photo.length();
                if(size<=2_000_000){o.put("avatar_photo",c.photo);photoBytes=size;result.photos++;photoChanged=true;}else result.photosSkipped++;
            }
            if(more)result.merged++;else if(renamed||photoChanged)result.updated++;else result.skipped++;
        }
        if(result.changed())save(tenant,a);return result;
    }
    synchronized void editLocal(String tenant,String id,String name,List<String> raw)throws Exception{
        ContactTransfer.Contact contact=new ContactTransfer.Contact(name,raw,"");
        if(contact.numbers.isEmpty())throw new IllegalArgumentException("Phone number required");
        JSONArray a=copy(tenant);JSONObject old=id.isEmpty()?null:find(a,id);
        if(!id.isEmpty()&&old==null)throw new IllegalArgumentException("Unknown contact");
        Set<String> incoming=new HashSet<>(contact.numbers);
        for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);if(o==old)continue;for(String n:numbers(o.getJSONObject("info")))if(incoming.contains(n))throw new IllegalArgumentException("Number belongs to another contact");}
        JSONObject info=new JSONObject();
        if(old!=null){JSONObject prior=old.getJSONObject("info");for(Iterator<String> it=prior.keys();it.hasNext();){String k=it.next();if(!phoneField(k))info.put(k,prior.getString(k));}}
        info.put("$firstname",contact.name);info.remove("$lastname");
        addNumbers(info,contact.numbers);
        if(old==null){a.put(obj("aid",UUID.randomUUID().toString(),"phonebook","Personal","display_name",contact.name,"user",user,"shared",false,"info",info));}
        else{old.put("display_name",contact.name).put("info",info);old.remove("source_key");}
        save(tenant,a);
    }
    private static void addNumbers(JSONObject info,List<String> values)throws JSONException{
        Set<String> seen=new HashSet<>(numbers(info));
        for(String n:values){
            if(!seen.add(n))continue;
            String field=null;for(String k:PHONE_FIELDS)if(info.optString(k).isEmpty()){field=k;break;}
            if(field==null)for(int i=1;i<=100;i++){String k="$tel_extra_"+i;if(info.optString(k).isEmpty()){field=k;break;}}
            if(field==null||info.length()>=128)throw new IllegalStateException("Too many contact numbers");
            info.put(field,n);
        }
    }
    synchronized JSONObject delete(String tenant,JSONObject p)throws Exception{
        JSONArray ids=p.optJSONArray("aid");if(ids==null||ids.length()>200)throw new IllegalArgumentException("Invalid contacts");
        JSONArray a=load(tenant),out=new JSONArray(),done=new JSONArray();Set<String> wanted=new HashSet<>();
        for(int i=0;i<ids.length();i++)wanted.add(ids.getString(i));
        for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);String id=o.getString("aid");if(wanted.contains(id))done.put(id);else out.put(o);}
        save(tenant,out);return obj("succeeded",done);
    }
}
