package org.persisca.gsmgateway;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.json.*;
import org.java_websocket.WebSocket;
public class UcSmsCompatibilityTest {
    private static class Fake implements SmsChat {
        final Map<String,String> peers=new LinkedHashMap<>();
        String sentPeer,sentText;
        Fake(){peers.put(SmsProtocol.BUDDY,"New SMS");peers.put(SmsProtocol.thread("09123456789"),"09123456789");peers.put(SmsProtocol.thread("09351234567"),"09351234567");}
        public boolean bindOwner(String t){return "test".equals(t);}
        public Map<String,String> contacts(){return peers;}
        public String addRecipient(String n){String k=SmsProtocol.thread(n);peers.put(k,n);return k;}
        public List<Message> unread(){return Arrays.asList(new Message(1,1796000000000L,"سلام",false,SmsProtocol.thread("09123456789")),new Message(2,1796000000000L,"hello",false,SmsProtocol.thread("09351234567")));}
        public List<Message> history(String p,int l,long b,long e,boolean asc){return Collections.singletonList(new Message(1,1796000000000L,"history",false,p));}
        public void read(long id){}
        public Message send(String p,String t){sentPeer=p;sentText=t;return new Message(3,1796000000000L,t,true,p);}
        public boolean canSend(){return true;}
    }
    private static class Peer{
        final List<JSONObject> wire=new ArrayList<>();boolean closed;
        WebSocket socket=(WebSocket)Proxy.newProxyInstance(WebSocket.class.getClassLoader(),new Class[]{WebSocket.class},(p,m,a)->{
            switch(m.getName()){case "isOpen":return !closed;case "send":if(a[0] instanceof String)wire.add(new JSONObject((String)a[0]));return null;case "close":closed=true;return null;case "hashCode":return System.identityHashCode(p);case "equals":return p==a[0];default:return null;}
        });
        JSONObject last(){return wire.get(wire.size()-1);}
        JSONObject result(int id)throws JSONException{for(JSONObject o:wire)if(o.optInt("id",-1)==id)return o.getJSONObject("result");throw new AssertionError("missing result");}
        JSONObject error(int id)throws JSONException{for(JSONObject o:wire)if(o.optInt("id",-1)==id)return o.getJSONObject("error");throw new AssertionError("missing error");}
    }
    private String md5(String s)throws Exception{StringBuilder b=new StringBuilder();for(byte v:MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8)))b.append(String.format(Locale.ROOT,"%02x",v&255));return b.toString();}
    private void rpc(UcSmsServer u,Peer p,int id,String method,JSONObject params)throws JSONException{u.receive(p.socket,new JSONObject().put("jsonrpc","2.0").put("id",id).put("method",method).put("params",params).toString());}
    @Test public void actualNonceFlowAndSeparateChats()throws Exception{
        Fake db=new Fake();UcSmsServer u=new UcSmsServer("1001","password-1234".getBytes(StandardCharsets.UTF_8),db,s->{});
        Map<String,String> storage=new HashMap<>();
        PrivatePhonebook book=new PrivatePhonebook("1001",new PrivatePhonebook.Storage(){
            public String load(String tenant){return storage.getOrDefault(tenant,"[]");}
            public void save(String tenant,String data){storage.put(tenant,data);}
        });
        book.set("test",new JSONObject().put("display_name","Saved contact").put("info",new JSONObject().put("$tel_mobile","09123456789")));
        u.configurePhonebook(book);
        Peer first=new Peer(),other=new Peer(),auth=new Peer();
        String url="/uc/wssep?tenant=test&user=1001";
        u.open(first.socket,url);String nonce=first.last().getJSONObject("params").getString("nonce");u.close(first.socket);
        u.open(other.socket,url);u.close(other.socket);
        u.open(auth.socket,url+"&password="+md5("1001:"+nonce+":"+md5("password-1234")));
        assertFalse(auth.closed);assertTrue(auth.last().getJSONObject("params").getBoolean("result"));
        rpc(u,auth,1,"GetProperties",new JSONObject());assertEquals(3,auth.result(1).getJSONObject("buddylist").getJSONArray("user").length());assertEquals("You",auth.result(1).getJSONObject("profile").getString("name"));
        rpc(u,auth,2,"GetAllUsers",new JSONObject());assertEquals(3,auth.result(2).getJSONArray("user").length());
        JSONArray users=auth.result(2).getJSONArray("user");
        assertEquals("+989123456789",users.getJSONObject(1).getString("user_id"));assertEquals("Saved contact",users.getJSONObject(1).getString("user_name"));
        assertEquals("+989351234567",users.getJSONObject(2).getString("user_name"));
        rpc(u,auth,3,"SubscribeStatus",new JSONObject());rpc(u,auth,4,"GetUnreadText",new JSONObject());
        JSONArray a=auth.result(4).getJSONArray("message");assertEquals("+989123456789",a.getJSONObject(0).getJSONObject("sender").getString("user_id"));assertNotEquals(a.getJSONObject(0).getJSONObject("sender").getString("user_id"),a.getJSONObject(1).getJSONObject("sender").getString("user_id"));
        rpc(u,auth,5,"SearchTexts",new JSONObject().put("user_id",SmsProtocol.thread("09123456789")));assertEquals(SmsProtocol.thread("09123456789"),auth.result(5).getJSONObject("senders").getJSONObject("sms").getString("user_id"));
        JSONObject target=new JSONObject().put("tenant","test").put("user_id","09123456789");
        rpc(u,auth,6,"SendText",new JSONObject().put("target",new JSONArray().put(target)).put("ctype",1).put("text","سلام"));
        assertEquals("+989123456789",auth.result(6).getJSONArray("topic_ids").getJSONObject(0).getString("topic_id"));
        rpc(u,auth,7,"SearchTexts",new JSONObject().put("user_id","09123456789"));
        assertEquals("09123456789",auth.result(7).getJSONObject("senders").getJSONObject("sms").getString("user_id"));
        assertEquals(SmsProtocol.thread("09123456789"),db.sentPeer);assertEquals("سلام",db.sentText);assertEquals(3,auth.result(6).getInt("action_id"));
        rpc(u,auth,8,"SearchTexts",new JSONObject().put("user_id","sms-num-09123456789"));
        assertEquals("sms-num-09123456789",auth.result(8).getJSONObject("senders").getJSONObject("sms").getString("user_id"));
        Peer replay=new Peer();u.open(replay.socket,url+"&password="+md5("1001:"+nonce+":"+md5("password-1234")));assertTrue(replay.closed);u.shutdown();
    }
    @Test public void avatarStatusAuthenticatedAndDistinct()throws Exception{
        Fake db=new Fake();List<String> issued=new ArrayList<>(),revoked=new ArrayList<>();
        UcSmsServer u=new UcSmsServer("1001","password-1234".getBytes(StandardCharsets.UTF_8),db,s->{});
        u.configureAvatars(new AvatarProvider(){
            public String url(String tenant,String peer,String name,boolean self){assertEquals("test",tenant);issued.add(peer);return "https://gateway.local:12345/avatar/"+(self?"own":peer);}
            public void revoke(String tenant){revoked.add(tenant);}
        });
        Peer challenge=new Peer(),auth=new Peer();String url="/uc/wssep?tenant=test&user=1001";
        u.open(challenge.socket,url);assertTrue(issued.isEmpty());String nonce=challenge.last().getJSONObject("params").getString("nonce");u.close(challenge.socket);
        u.open(auth.socket,url+"&password="+md5("1001:"+nonce+":"+md5("password-1234")));
        rpc(u,auth,1,"GetProperties",new JSONObject());
        assertTrue(auth.result(1).getJSONObject("profile").getString("profile_image_url").endsWith("/own"));
        JSONArray buddies=auth.result(1).getJSONObject("buddylist").getJSONArray("user");
        assertEquals(3,buddies.length());
        for(int i=0;i<buddies.length();i++){
            assertEquals(0,buddies.getJSONObject(i).getInt("status"));
            assertEquals("SMS - presence unknown",buddies.getJSONObject(i).getString("display"));
        }
        assertEquals(1,auth.result(1).getJSONObject("settings").getInt("initial_status"));
        rpc(u,auth,2,"SubscribeStatus",new JSONObject());
        Map<String,String> images=new HashMap<>();
        for(JSONObject msg:auth.wire)if("StatusNotified".equals(msg.optString("method"))){
            JSONObject x=msg.getJSONObject("params").getJSONArray("users").getJSONObject(0);
            String peer=x.getJSONObject("sender").getString("user_id");
            JSONObject param=x.getJSONObject("client_param");
            assertEquals("1001".equals(peer)?1:0,param.getInt("status"));
            assertEquals("1001".equals(peer)?"":"SMS - presence unknown",param.getString("display"));
            images.put(peer,new JSONObject(param.getString("ucclient_customized_status")).getString("myProfileImageUrl"));
        }
        assertEquals(4,images.size());assertTrue(images.get("1001").endsWith("/own"));
        assertNotEquals(images.get("+989123456789"),images.get("+989351234567"));
        rpc(u,auth,3,"GetUnreadText",new JSONObject());assertEquals(2,auth.result(3).getJSONArray("message").length());
        u.close(auth.socket);assertEquals(Collections.singletonList("test"),revoked);u.shutdown();
    }
    @Test public void sendBeforeSubscribeIsDeniedWithSafeReason()throws Exception{
        Fake db=new Fake();List<String> events=new ArrayList<>();
        UcSmsServer u=new UcSmsServer("1001","password-1234".getBytes(StandardCharsets.UTF_8),db,events::add);
        Peer challenge=new Peer(),auth=new Peer();String url="/uc/wssep?tenant=test&user=1001";
        u.open(challenge.socket,url);String nonce=challenge.last().getJSONObject("params").getString("nonce");
        u.open(auth.socket,url+"&password="+md5("1001:"+nonce+":"+md5("password-1234")));
        JSONObject target=new JSONObject().put("tenant","test").put("user_id",SmsProtocol.thread("09123456789"));
        rpc(u,auth,1,"SendText",new JSONObject().put("target",new JSONArray().put(target)).put("ctype",1).put("text","hello"));
        assertEquals(-32001,auth.error(1).getInt("code"));
        assertTrue(events.contains("UC RPC denied: SendText reason=chat-not-ready"));
        u.shutdown();
    }
    @Test public void staleUcIsRetiredAndUnreadHistorySurvives()throws Exception{
        Fake db=new Fake();java.util.concurrent.atomic.AtomicLong clock=new java.util.concurrent.atomic.AtomicLong(1000);
        UcSmsServer u=new UcSmsServer("1001","password-1234".getBytes(StandardCharsets.UTF_8),db,s->{},clock::get);
        Peer challenge=new Peer(),auth=new Peer();String url="/uc/wssep?tenant=test&user=1001";
        u.open(challenge.socket,url);String nonce=challenge.last().getJSONObject("params").getString("nonce");u.close(challenge.socket);
        u.open(auth.socket,url+"&password="+md5("1001:"+nonce+":"+md5("password-1234")));
        assertFalse(u.fresh("test"));
        rpc(u,auth,1,"SubscribeStatus",new JSONObject());assertTrue(u.fresh("test"));assertFalse(u.fresh("other"));
        clock.addAndGet(SmsNotificationRouter.UC_FRESH_MS+1);
        assertFalse(u.fresh("test"));assertTrue(auth.socket.isOpen());
        rpc(u,auth,2,"keepalive",new JSONObject());assertTrue(u.fresh("test"));
        SmsChat.Message row=db.unread().get(0);
        assertFalse(u.publish(row,"other"));assertTrue(u.publish(row,"test"));
        assertEquals("RecvText",auth.last().getString("method"));assertEquals(row.id,auth.last().getJSONObject("params").getLong("action_id"));
        clock.addAndGet(SmsNotificationRouter.UC_FRESH_MS+1);u.retireStale("other");assertFalse(auth.closed);
        u.retireStale("test");assertTrue(auth.closed);assertFalse(u.publish(row,"test"));u.close(auth.socket);
        Peer ch2=new Peer(),auth2=new Peer();u.open(ch2.socket,url);String n2=ch2.last().getJSONObject("params").getString("nonce");u.close(ch2.socket);
        u.open(auth2.socket,url+"&password="+md5("1001:"+n2+":"+md5("password-1234")));
        rpc(u,auth2,3,"SubscribeStatus",new JSONObject());rpc(u,auth2,4,"GetUnreadText",new JSONObject());
        assertEquals(2,auth2.result(4).getJSONArray("message").length());assertEquals(row.id,auth2.result(4).getJSONArray("message").getJSONObject(0).getLong("action_id"));u.shutdown();
    }
    @Test public void addressesAndReplies(){assertEquals("+989123456789",SmsProtocol.peerAddress(SmsProtocol.thread("۰۹۱۲۳۴۵۶۷۸۹")));assertEquals("+989123456789",SmsProtocol.peerAddress(SmsProtocol.thread("00989123456789")));assertEquals("Bank",SmsProtocol.peerAddress(SmsProtocol.thread("Bank")));assertEquals("سلام & test",SmsProtocol.direct("09123456789","سلام &amp; test").text);}
    @Test(expected=IllegalArgumentException.class) public void bankNotSmsDestination(){SmsProtocol.direct("Bank","hello");}
}
