package org.persisca.gsmgateway;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.function.Consumer;
import org.java_websocket.WebSocket;
import org.json.*;

/** Minimal UC JSON-RPC endpoint, verified against Brekeke ucclient.js. */
final class UcSmsServer {
    private static final long NONCE_MS=30000;
    // Stock Brekeke has no unknown-presence state and maps omitted/unknown codes to 0.
    // Use its non-green fallback for SMS-only peers, with an explicit unknown label.
    private static final int SMS_PRESENCE_FALLBACK=0;
    private static final String SMS_PRESENCE_TEXT="SMS - presence unknown";
    private static final class Challenge{final String nonce;final long until;Challenge(String n,long t){nonce=n;until=t;}}
    private static final class Denied extends SecurityException{final String reason;Denied(String r){super(r);reason=r;}}
    private static Denied denied(String reason){return new Denied(reason);}
    private final String user;private final byte[] password;private final SmsChat chat;private final Consumer<String> log;
    private PrivatePhonebook phonebook;
    private AvatarProvider avatars;
    synchronized void configureAvatars(AvatarProvider value){avatars=value;}
    private String avatarUrl(String t,String peer,String name,boolean self){
        if(avatars==null)return "";
        try{return avatars.url(t,peer,name,self);}catch(Exception e){return "";}
    }
    private void avatarStatus(JSONObject param,String t,String peer,String name,boolean self)throws JSONException{
        String url=avatarUrl(t,peer,name,self);
        if(!url.isEmpty())param.put("ucclient_customized_status",obj("myProfileImageUrl",url).toString());
    }
    private void selfAvatar(WebSocket c,String t)throws JSONException{
        if(avatars==null)return;
        JSONObject param=obj("status",1,"display","","name","You");avatarStatus(param,t,user,"You",true);
        if(param.has("ucclient_customized_status"))notify(c,"StatusNotified",obj("users",new JSONArray().put(obj("sender",SmsProtocol.sender(t,user),"client_param",param))));
    }
    synchronized void configurePhonebook(PrivatePhonebook book){phonebook=book;}
    private Map<String,String> directory(String tenant)throws Exception{
        Map<String,String> names=phonebook==null?Collections.emptyMap():phonebook.names(tenant);
        LinkedHashMap<String,String> out=new LinkedHashMap<>();
        for(Map.Entry<String,String> e:chat.contacts().entrySet()){
            String p=SmsProtocol.internalPeer(e.getKey());
            String fallback=SmsProtocol.BUDDY.equals(p)?e.getValue():SmsProtocol.peerAddress(p);
            out.put(p,SmsProtocol.BUDDY.equals(p)?fallback:ContactIdentity.display(names,fallback));
        }
        return out;
    }
    synchronized void refreshNames(){for(WebSocket c:new ArrayList<>(ready)){String t=sessions.get(c);if(t!=null&&c.isOpen())try{if(avatars!=null)try{avatars.revoke(t);}catch(Exception ignored){}selfAvatar(c,t);for(Map.Entry<String,String> e:directory(t).entrySet())sendStatus(c,t,e.getKey(),e.getValue());}catch(Exception e){log.accept("UC contact refresh unavailable");}}}
    private final Map<String,List<Challenge>> nonces=new HashMap<>();
    private final Map<WebSocket,String> sessions=new HashMap<>();
    private final Set<WebSocket> paths=new HashSet<>();
    private final Set<WebSocket> ready=new HashSet<>();
    private final Map<WebSocket,Long> lastActivity=new HashMap<>();
    private final java.util.function.LongSupplier monotonic;
    private static long monotonicMs(){return System.nanoTime()/1000000L;}
    private long failureWindow;private int failures;
    private void reject(WebSocket c,String why){log.accept("UC authentication rejected: "+why);c.close(1008,"UC authentication failed");}
    private final SecureRandom rng=new SecureRandom();
    UcSmsServer(String u,byte[] p,SmsChat c,Consumer<String> logger){this(u,p,c,logger,UcSmsServer::monotonicMs);}
    UcSmsServer(String u,byte[] p,SmsChat c,Consumer<String> logger,java.util.function.LongSupplier clock){user=u;password=p.clone();chat=c;log=logger;monotonic=clock;}
    synchronized boolean fresh(String tenant){
        long now=monotonic.getAsLong();
        for(WebSocket c:ready)if(c.isOpen()&&tenant.equals(sessions.get(c))&&SmsNotificationRouter.fresh(now,lastActivity.getOrDefault(c,-1L)))return true;
        return false;
    }
    synchronized void retireStale(String tenant){
        long now=monotonic.getAsLong();
        for(WebSocket c:new ArrayList<>(ready))if(tenant.equals(sessions.get(c))&&!SmsNotificationRouter.fresh(now,lastActivity.getOrDefault(c,-1L))){
            ready.remove(c);lastActivity.remove(c);
            if(c.isOpen())c.close(1001,"Reconnect chat");
        }
    }
    synchronized boolean has(WebSocket c){return paths.contains(c);}
    synchronized boolean connected(){return !ready.isEmpty();}
    private static String md5(byte[] b)throws Exception{StringBuilder out=new StringBuilder();for(byte v:MessageDigest.getInstance("MD5").digest(b))out.append(String.format(Locale.ROOT,"%02x",v&255));return out.toString();}
    private static JSONObject obj(Object... p)throws JSONException{JSONObject o=new JSONObject();for(int i=0;i<p.length;i+=2)o.put((String)p[i],p[i+1]);return o;}
    private static void notify(WebSocket c,String method,JSONObject p)throws JSONException{if(c.isOpen())c.send(obj("jsonrpc","2.0","method",method,"params",p).toString());}
    private static void reply(WebSocket c,Object id,Object result)throws JSONException{if(id!=null&&id!=JSONObject.NULL&&c.isOpen())c.send(obj("jsonrpc","2.0","id",id,"result",result).toString());}
    private static void error(WebSocket c,Object id,int code,String reason){try{if(id!=null&&id!=JSONObject.NULL&&c.isOpen())c.send(obj("jsonrpc","2.0","id",id,"error",obj("code",code,"message",reason)).toString());}catch(Exception ignored){}}
    private static Map<String,String> query(String target)throws Exception{
        if(target.length()>2048)throw new IllegalArgumentException();Map<String,String> q=new HashMap<>();int i=target.indexOf('?');if(i<0)return q;
        for(String v:target.substring(i+1).split("&")){String[] a=v.split("=",2);if(a.length!=2)continue;String k=URLDecoder.decode(a[0],"UTF-8");if(Arrays.asList("tenant","user","password").contains(k)&&q.put(k,URLDecoder.decode(a[1],"UTF-8"))!=null)throw new IllegalArgumentException();}
        return q;
    }
    synchronized void open(WebSocket c,String target){
        paths.add(c);
        try{
            if(paths.size()>4){c.close(1013,"Busy");return;}
            Map<String,String> q=query(target);String t=q.getOrDefault("tenant","");String p=q.get("password");
            log.accept("UC socket opened: "+(p==null||p.isEmpty()?"challenge requested":"proof supplied"));
            if(!user.equals(q.get("user"))||!t.matches("[A-Za-z0-9._-]{0,64}")){reject(c,"account or tenant mismatch");return;}
            long now=System.currentTimeMillis();if(now-failureWindow>60000){failures=0;failureWindow=now;}if(failures>=12){reject(c,"rate limited");return;}nonces.values().forEach(x->x.removeIf(n->n.until<now));nonces.entrySet().removeIf(x->x.getValue().isEmpty());
            if(p==null||p.isEmpty()){
                if(nonces.size()>=8&&!nonces.containsKey(t)){c.close(1013,"Busy");return;}
                byte[] n=new byte[24];rng.nextBytes(n);String nonce=Base64.getUrlEncoder().withoutPadding().encodeToString(n);
                List<Challenge> list=nonces.computeIfAbsent(t,k->new ArrayList<>());if(list.size()>=4)list.remove(0);list.add(new Challenge(nonce,now+NONCE_MS));
                notify(c,"ActionStatus",obj("result",false,"nonce",nonce,"tenant",t,"code",1,"tstamp",now));log.accept("UC nonce challenge sent");return;
            }
            List<Challenge> list=nonces.getOrDefault(t,Collections.emptyList());Challenge matched=null;
            for(Challenge ch:list){String expected=md5((user+":"+ch.nonce+":"+md5(password)).getBytes(StandardCharsets.UTF_8));if(ch.until>=now&&MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),p.getBytes(StandardCharsets.UTF_8)))matched=ch;}
            if(matched==null){failures++;reject(c,list.isEmpty()?"missing or expired challenge":"invalid challenge proof");return;}
            list.remove(matched);log.accept("UC challenge proof verified");
            try{if(!chat.bindOwner(t)){reject(c,"SMS disabled or history owner mismatch");return;}}catch(Exception e){reject(c,"SMS store initialization "+e.getClass().getSimpleName());return;}
            for(WebSocket old:new ArrayList<>(sessions.keySet()))if(old!=c)old.close(1001,"Reconnected");
            sessions.put(c,t);notify(c,"ActionStatus",obj("result",true,"type",3,"tstamp",now,"properties",obj("chat_session_id",1,"dlk","","buddy_mode",1,"optional_config",obj("buddy_max",201)),"sii",obj()));
            log.accept("UC SMS account authenticated");
        }catch(Exception e){reject(c,"handshake "+e.getClass().getSimpleName());}
    }
    private JSONObject buddy(String t,String id,String name)throws JSONException{return obj("tenant",t,"user_id",id,"name",name,"group","SMS","status",SMS_PRESENCE_FALLBACK,"display",SMS_PRESENCE_TEXT,"block_settings",obj());}
    private JSONObject profile(String t)throws JSONException{return obj("tenant",t,"user_id",user,"name","You","user_type",3,"profile_image_url",avatarUrl(t,user,"You",true));}
    private JSONObject properties(String t)throws Exception{JSONArray a=new JSONArray();for(Map.Entry<String,String> e:directory(t).entrySet())a.put(buddy(t,SmsProtocol.wirePeer(e.getKey()),e.getValue()));return obj("profile",profile(t),"settings",obj("initial_status",1),"buddylist",obj("screened",false,"user",a));}
    private JSONObject allUsers(String t)throws Exception{JSONArray a=new JSONArray();for(Map.Entry<String,String> e:directory(t).entrySet())a.put(obj("tenant",t,"user_id",SmsProtocol.wirePeer(e.getKey()),"user_name",e.getValue(),"user_group","SMS","disabledBuddy",false));return obj("user",a);}
    private void sendStatus(WebSocket c,String t,String peer,String name)throws Exception{
        JSONObject param=obj("status",SMS_PRESENCE_FALLBACK,"display",SMS_PRESENCE_TEXT,"name",name);
        avatarStatus(param,t,peer,name,false);
        notify(c,"StatusNotified",obj("users",new JSONArray().put(obj("sender",SmsProtocol.sender(t,SmsProtocol.wirePeer(peer)),"client_param",param))));
    }
    private void status(WebSocket c,String t,String peer)throws Exception{String internal=SmsProtocol.internalPeer(peer);String name=directory(t).get(internal);if(name==null&&!SmsProtocol.BUDDY.equals(internal)){String number=SmsProtocol.peerAddress(internal);name=new ContactIdentity(phonebook).display(t,number);}if(name!=null)sendStatus(c,t,internal,name);}
    private static long parseTime(String value,long fallback){try{if(value==null||value.isEmpty()||value.equals("null"))return fallback;try{return Long.parseLong(value);}catch(NumberFormatException ignored){}java.text.SimpleDateFormat f=new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.ROOT);f.setTimeZone(TimeZone.getTimeZone("UTC"));return f.parse(value).getTime();}catch(Exception e){return fallback;}}
    synchronized void receive(WebSocket c,String wire){
        String tenant=sessions.get(c);if(tenant==null){try{JSONObject q=new JSONObject(wire);if("Logout".equals(q.optString("method"))){c.close(1000,"Logout");return;}}catch(Exception ignored){}reject(c,"RPC before authentication");return;}
        Object id=null;String method="unknown";
        try{
            JSONObject q=new JSONObject(wire);id=q.opt("id");if(!"2.0".equals(q.optString("jsonrpc"))||!(id==null||id==JSONObject.NULL||id instanceof String||id instanceof Number)){c.close(1008,"Invalid UC request");return;}
            JSONObject p=q.optJSONObject("params");if(p==null)p=new JSONObject();
            method=q.optString("method");Object result;
            if(Arrays.asList("GetProperties","GetAllUsers","SubscribeStatus","GetUnreadText","SearchTexts","SendText").contains(method))log.accept("UC RPC: "+method);
            long now=System.currentTimeMillis();
            switch(method){
                case "GetProperties":if(!user.equals(p.optString("user_id",user))||!tenant.equals(p.optString("tenant",tenant)))throw denied("account-or-tenant");result=properties(tenant);break;
                case "GetAllUsers":result=allUsers(tenant);break;
                case "SubscribeStatus":result=obj("tstamp",now);ready.add(c);log.accept("UC SMS chat ready");break;
                case "ChangeStatus":result=obj("tstamp",now,"dlk","");break;
                case "keepalive":notify(c,"keepalive",obj("tstamp",now));result=obj("tstamp",now);break;
                case "GetUnreadText":{
                    requireReady(c);JSONArray arr=new JSONArray();for(SmsChat.Message m:chat.unread())arr.put(SmsProtocol.incoming(m,tenant));result=obj("tstamp",now,"message",arr,"complete",true);break;}
                case "ReadText":{
                    requireReady(c);JSONArray a=p.optJSONArray("message");if(a!=null&&a.length()<=250)for(int i=0;i<a.length();i++){JSONObject v=a.optJSONObject(i);if(v!=null)chat.read(v.optLong("action_id",-1));}result=obj("tstamp",now);break;}
                case "SearchTexts":{
                    requireReady(c);String peer=p.optString("user_id");if(!p.isNull("tenant")&&!tenant.equals(p.optString("tenant")))throw denied("search-recipient-or-tenant");String internal=SmsProtocol.internalPeer(peer);
                    int limit=Math.max(1,Math.min(100,p.optInt("max",50)));long begin=parseTime(p.optString("begin"),0),end=parseTime(p.optString("end"),Long.MAX_VALUE);
                    JSONArray a=new JSONArray();for(SmsChat.Message m:chat.history(internal,limit,begin,end,p.optBoolean("asc")))a.put(obj("log_id",SmsProtocol.id(m.id,m.time),"content",SmsProtocol.escape(m.text),"ctype",1,"sender",m.outgoing?"self":"sms","tstamp",m.time,"topic_id",peer));
                    result=obj("logs",a,"senders",obj("self",SmsProtocol.sender(tenant,user),"sms",SmsProtocol.sender(tenant,peer)),"complete",a.length()<limit);break;}
                case "SendText":{
                    requireReady(c);JSONArray a=p.optJSONArray("target");JSONObject dst=a==null||a.length()!=1?null:a.optJSONObject(0);
                    if(dst==null)throw denied("send-target-shape");
                    String peer=dst.optString("user_id");
                    String internal;try{internal=SmsProtocol.internalPeer(peer);}catch(IllegalArgumentException e){throw denied("send-recipient-id");}
                    if(!tenant.equals(dst.optString("tenant",tenant)))throw denied("send-tenant");
                    if(p.optInt("ctype")!=1)throw denied("send-content-type");
                    if(SmsProtocol.BUDDY.equals(peer)){String newPeer=chat.addRecipient(SmsProtocol.unescape(p.optString("text","")));status(c,tenant,newPeer);log.accept("UC SMS recipient added through setup chat");result=obj("action_id",now,"tstamp",now,"topic_ids",new JSONArray().put(obj("tenant",tenant,"user_id",peer,"topic_id",peer)));break;}
                    if(!chat.canSend())throw new IllegalStateException("SMS sending disabled");
                    SmsChat.Message m=chat.send(internal,p.optString("text",""));log.accept("UC SMS SendText accepted by backend");result=obj("action_id",m.id,"tstamp",m.time,"topic_ids",new JSONArray().put(obj("tenant",tenant,"user_id",SmsProtocol.wirePeer(m.peer),"topic_id",SmsProtocol.wirePeer(m.peer))));if(!internal.equals(m.peer))status(c,tenant,m.peer);break;}
                case "Logout":reply(c,id,obj());c.close(1000,"Logout");return;
                default:error(c,id,-32601,"Unsupported UC method");return;
            }
            // Successful authenticated application RPC, not TCP pong or server transmission.
            if(ready.contains(c))lastActivity.put(c,monotonic.getAsLong());
            reply(c,id,result);
            if("SubscribeStatus".equals(method)){selfAvatar(c,tenant);for(Map.Entry<String,String> e:directory(tenant).entrySet())sendStatus(c,tenant,e.getKey(),e.getValue());}
        }catch(SecurityException e){
            String reason=e instanceof Denied?((Denied)e).reason:("Unknown SMS contact".equals(e.getMessage())?"recipient-not-in-directory":"storage-authorization");
            log.accept("UC RPC denied: "+method+" reason="+reason);error(c,id,-32001,"Access denied");
        }catch(IllegalArgumentException e){
            if("SendText".equals(method))log.accept("UC SMS SendText rejected: invalid destination or text");
            error(c,id,-32602,"Use number: message; ordinary mobile number only");
        }catch(IllegalStateException e){
            if("SendText".equals(method))log.accept("UC SMS SendText blocked: disabled, rate limited or no default SIM");
            error(c,id,-32002,"SMS disabled, rate limited or no default SIM");
        }catch(Exception e){error(c,id,-32003,"SMS operation failed");log.accept("UC SMS operation failed: "+e.getClass().getSimpleName());}
    }
    private void requireReady(WebSocket c){if(!ready.contains(c))throw denied("chat-not-ready");}
    synchronized void directoryChanged(String peer){for(WebSocket c:new ArrayList<>(ready)){String t=sessions.get(c);if(t!=null&&c.isOpen())try{status(c,t,peer);}catch(Exception ignored){}}}
    synchronized boolean publish(SmsChat.Message m){return publish(m,null);}
    synchronized boolean publish(SmsChat.Message m,String tenant){
        for(WebSocket c:new ArrayList<>(ready)){
            String t=sessions.get(c);if(t==null||(tenant!=null&&!tenant.equals(t))||!c.isOpen())continue;
            try{
                status(c,t,m.peer);
                if(!c.isOpen())continue;
                c.send(obj("jsonrpc","2.0","method","RecvText","params",SmsProtocol.incoming(m,t)).toString());
                return true;
            }catch(Exception ignored){}
        }
        return false;
    }
    synchronized void close(WebSocket c){paths.remove(c);ready.remove(c);lastActivity.remove(c);String t=sessions.remove(c);if(t!=null&&avatars!=null&&!sessions.containsValue(t))try{avatars.revoke(t);}catch(Exception ignored){}}
    synchronized void shutdown(){if(avatars!=null)for(String t:new HashSet<>(sessions.values()))try{avatars.revoke(t);}catch(Exception ignored){}for(WebSocket c:new ArrayList<>(paths))try{c.close(1001,"Gateway stopped");}catch(Exception ignored){}paths.clear();sessions.clear();ready.clear();lastActivity.clear();nonces.clear();Arrays.fill(password,(byte)0);}
}
