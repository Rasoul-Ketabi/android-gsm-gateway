package org.persisca.gsmgateway;

import java.security.*;
import java.util.*;

/** In-memory bearer capabilities; never expose a number, name, or tenant in a URL. */
final class AvatarTickets {
    static final class Image{
        final byte[] bytes;final String type;
        Image(byte[] data,String mime){
            if(data==null||data.length==0||data.length>65536||!Arrays.asList("image/png","image/jpeg").contains(mime))throw new IllegalArgumentException("Invalid avatar");
            bytes=data.clone();type=mime;
        }
    }
    private static final class Entry{final String token,tenant,key;final Image image;Entry(String token,String tenant,String key,Image image){this.token=token;this.tenant=tenant;this.key=key;this.image=image;}}
    private final Map<String,Entry> byToken=new HashMap<>();
    private final LinkedHashMap<String,Entry> byPeer=new LinkedHashMap<>(16,.75f,true);
    private final SecureRandom rng=new SecureRandom();
    synchronized String issue(String tenant,String peer,Image image){
        String key=tenant+'\0'+peer;Entry old=byPeer.get(key);
        if(old!=null&&old.image.type.equals(image.type)&&Arrays.equals(old.image.bytes,image.bytes))return old.token;
        if(old!=null)byToken.remove(old.token);
        byte[] random=new byte[24];rng.nextBytes(random);String token=Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        Entry e=new Entry(token,tenant,key,image);byPeer.put(key,e);byToken.put(token,e);
        while(byPeer.size()>512){Iterator<Entry> it=byPeer.values().iterator();Entry x=it.next();it.remove();byToken.remove(x.token);}
        return token;
    }
    synchronized Image get(String token){Entry e=byToken.get(token);return e==null?null:new Image(e.image.bytes,e.image.type);}
    synchronized void revoke(String tenant){
        Iterator<Entry> it=byPeer.values().iterator();while(it.hasNext()){Entry e=it.next();if(e.tenant.equals(tenant)){it.remove();byToken.remove(e.token);}}
    }
    synchronized void clear(){byToken.clear();byPeer.clear();}
}
