package org.persisca.gsmgateway;

import java.io.InputStream;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import javax.net.ssl.*;
import org.json.*;
import org.java_websocket.WebSocket;
import org.java_websocket.drafts.Draft_6455;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.DefaultSSLWebSocketServerFactory;
import org.java_websocket.server.WebSocketServer;

/** Independent, authenticated PAL subset for the local push feasibility test. */
public final class PalProbe extends WebSocketServer {
    public static final class Identity {
        public final SSLContext tls; public final String spki; private final java.security.cert.X509Certificate certificate;
        Identity(SSLContext t,String h,java.security.cert.X509Certificate c){tls=t;spki=h;certificate=c;}
        public boolean matchesHost(String host)throws Exception{Collection<List<?>> names=certificate.getSubjectAlternativeNames();if(names!=null)for(List<?> n:names)if(n.size()>=2&&Integer.valueOf(2).equals(n.get(0))&&host.equalsIgnoreCase(String.valueOf(n.get(1))))return true;return false;}
    }
    private final byte[] password;
    private final String user, ssid, spki;
    private final Consumer<String> log;
    private final LpcServer lpc;
    private final SipLab sip;
    private final ExecutorService wakeWorker=Executors.newSingleThreadExecutor();
    private UcSmsServer uc;private SmsChat sms;private boolean smsPreview;
    private final SmsNotificationRouter smsRouter=new SmsNotificationRouter();
    private PrivatePhonebook phonebook;
    private volatile ContactIdentity identities=new ContactIdentity(null);
    void configureAvatars(AvatarProvider provider){if(uc!=null)uc.configureAvatars(provider);}
    void configurePhonebook(PrivatePhonebook value){phonebook=value;identities=new ContactIdentity(value);if(uc!=null)uc.configurePhonebook(value);}
    private String advertisedHost="";private volatile boolean listenerFailed,palReached;
    boolean palReached(){return palReached;}
    public boolean listenerFailed(){return listenerFailed;}
    public void configureSms(SmsChat backend,boolean preview){sms=backend;smsPreview=preview;uc=new UcSmsServer(user,password,backend,log);uc.configurePhonebook(phonebook);}
    public boolean smsConnected(){return uc!=null&&uc.connected();}
    public void smsDirectoryChanged(String peer){if(uc!=null)uc.directoryChanged(peer);}
    public void publishSms(SmsChat.Message m,boolean push){
        if(uc==null)return;
        String tenant=lastTenant;
        boolean lpcAvailable=false;
        if(push&&lpc!=null)try{lpcAvailable=lpc.hasSmsPeer(user,tenant)&&sms.bindOwner(tenant);}catch(Exception ignored){}
        final boolean useLpc=lpcAvailable;
        // Only compare channels belonging to the same authenticated tenant.
        SmsNotificationRouter.Route route=smsRouter.route(m.id,push,uc.fresh(tenant),useLpc,
            ()->uc.publish(m,useLpc?tenant:null),
            ()->{
                try{
                    if(!lpc.sendSmsNotice(user,tenant,m.id,SmsProtocol.wirePeer(m.peer),ContactIdentity.smsNoticeName(identities,tenant,SmsProtocol.peerAddress(m.peer),smsPreview),advertisedHost.isEmpty()?getAddress().getAddress().getHostAddress():advertisedHost,getPort(),smsPreview?m.text:"New SIM SMS — open Messages"))return false;
                    // Do not also deliver RecvText through a suspended socket.
                    // On next foreground sign-in GetUnreadText retrieves the stored message.
                    try{uc.retireStale(tenant);}catch(Exception e){log.accept("UC stale session cleanup unavailable");}
                    return true;
                }catch(Exception e){log.accept("LPC SMS notification unavailable");return false;}
            });
        log.accept("SMS notification route: "+route.name());
    }
    public void setAdvertisedHost(String host){advertisedHost=host;}
    private volatile LanPolicy lanPolicy;
    void restrictLan(LanPolicy policy){lanPolicy=policy;}
    private final Map<WebSocket,String> sessions=new ConcurrentHashMap<>();
    private final Map<WebSocket,String> challenges=new ConcurrentHashMap<>();
    private final SecureRandom rng=new SecureRandom();
    private volatile String lastTenant="";
    private Consumer<String> phonebookTenantObserver=t->{};
    void observePhonebookTenant(Consumer<String> observer){phonebookTenantObserver=observer;}
    void refreshPhonebookNames(){if(uc!=null)uc.refreshNames();}
    private static final Set<String> KNOWN=new HashSet<>(Arrays.asList("login","getProductInfo","ping","getExtensionProperties","getExtensions","getPhonebooks","getContactList","getContact","setContact","deleteContact","getUserMenu","getOptions","getVoicemails","pnmanage","createAuthHeader","getAuthInfo","setExtensionProperties"));
    public PalProbe(InetSocketAddress bind,SSLContext tls,String user,String password,Consumer<String> log){
        this(bind,tls,user,password,"","",null,log);
    }
    public PalProbe(InetSocketAddress bind,SSLContext tls,String user,String password,String ssid,String spki,LpcServer lpc,Consumer<String> log){
        super(bind,2,Collections.singletonList(new Draft_6455(Collections.emptyList(),Arrays.asList(new org.java_websocket.protocols.Protocol("sip"),new org.java_websocket.protocols.Protocol("")),65536)));
        if(!(bind.getAddress() instanceof Inet4Address)||!(bind.getAddress().isSiteLocalAddress()||bind.getAddress().isLoopbackAddress())||!user.matches("[A-Za-z0-9._-]{1,64}")||password.length()<12)throw new IllegalArgumentException("Invalid lab account or LAN address");
        this.user=user;this.password=password.getBytes(StandardCharsets.UTF_8);this.ssid=ssid;this.spki=spki;this.lpc=lpc;this.log=log;this.sip=new SipLab(log);if(lpc!=null){sip.configureWakeFailure(lpc::recoverWake);sip.configureWakeEvidence(lpc::sipRegistrationObserved,lpc::sipResponseObserved);}
        sip.configureCallerNames((phone,caller)->{
            String tenant=ContactIdentity.tenantForPhone(phone,user);
            return tenant==null?caller:identities.callName(tenant,caller);
        });
        setWebSocketFactory(new DefaultSSLWebSocketServerFactory(tls));setConnectionLostTimeout(30);setMaxPendingConnections(16);
    }
    public static Identity identity(InputStream in,char[] pass)throws Exception{
        KeyStore ks=KeyStore.getInstance("PKCS12");ks.load(in,pass);
        String alias=null;
        for(String a:Collections.list(ks.aliases()))if(ks.isKeyEntry(a)){if(alias!=null)throw new KeyStoreException("Multiple identities");alias=a;}
        if(alias==null)throw new KeyStoreException("Missing key entry");
        java.security.cert.X509Certificate cert=(java.security.cert.X509Certificate)ks.getCertificate(alias);cert.checkValidity();
        String hash=Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(cert.getPublicKey().getEncoded()));
        KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());km.init(ks,pass);
        SSLContext ctx=SSLContext.getInstance("TLS");ctx.init(km.getKeyManagers(),null,new SecureRandom());return new Identity(ctx,hash,cert);
    }
    public static SSLContext tls(InputStream in,char[] pass)throws Exception{return identity(in,pass).tls;}
    private static Map<String,String> query(String target)throws Exception{
        Map<String,String> result=new HashMap<>();int pos=target.indexOf('?');if(pos<0)return result;
        for(String item:target.substring(pos+1).split("&")){
            String[] p=item.split("=",2);String k=URLDecoder.decode(p[0],"UTF-8");
            if(Arrays.asList("login_user","login_password","tenant","Authorization","phoneid").contains(k)){
                if(p.length!=2||result.containsKey(k))throw new IllegalArgumentException("Invalid login field");
                result.put(k,URLDecoder.decode(p[1],"UTF-8"));
            }
        }return result;
    }
    private static String md5(byte[] data)throws Exception{
        StringBuilder b=new StringBuilder();for(byte v:MessageDigest.getInstance("MD5").digest(data))b.append(String.format(Locale.ROOT,"%02x",v&255));return b.toString();
    }
    private void active(WebSocket c,String tenant)throws JSONException{
        sessions.put(c,tenant);lastTenant=tenant;phonebookTenantObserver.accept(tenant);log.accept("PAL local account authenticated");
        c.send(new JSONObject().put("jsonrpc","2.0").put("method","notify_serverstatus").put("params",new JSONObject().put("status","active")).toString());
    }
    @Override public void onStart(){log.accept("WSS listener ready");}
    @Override public void onOpen(WebSocket c,ClientHandshake h){
        if(lanPolicy!=null&&!lanPolicy.allows(c.getRemoteSocketAddress())){log.accept("LAN security: nonlocal WSS peer rejected");c.close(1008,"Local network required");return;}
        if(getConnections().size()>18){log.accept("WSS global connection limit");c.close(1013,"Busy");return;}
        String path=h.getResourceDescriptor().split("\\?",2)[0];
        if("/uc/wssep".equals(path)||"/uc/ws".equals(path)){if(uc==null){c.close(1008,"SMS disabled");return;}uc.open(c,h.getResourceDescriptor());return;}
        if("/phone".equals(path)){
            if(sip.peerCount()>=10){log.accept("SIP transport limit");c.close(1013,"Busy");return;}
            try{Map<String,String> q=query(h.getResourceDescriptor());if(!"sip".equals(c.getProtocol().getProvidedProtocol())){log.accept("SIP auth rejected: subprotocol");c.close(1008,"SIP authentication failed");}else if(!sip.open(c,q.get("Authorization"),q.get("phoneid")))c.close(1008,"SIP authentication failed");}catch(Exception e){c.close(1008,"Invalid SIP connection");}return;
        }
        if(!"/pbx/ws".equals(path)){c.close(1008,"Unsupported path");return;}
        palReached=true;log.accept("PAL/PBX WebSocket opened");
        if(sessions.size()+challenges.size()>=8){log.accept("PAL transport limit");c.close(1013,"Busy");return;}
        try{
            Map<String,String> q=query(h.getResourceDescriptor());String tenant=q.getOrDefault("tenant","");
            if(!user.equals(q.get("login_user"))||!tenant.matches("[A-Za-z0-9._-]{0,64}")){log.accept("PAL login rejected: account-or-tenant");c.close(1008,"Authentication failed");return;}
            if(q.containsKey("login_password")){
                if(!MessageDigest.isEqual(password,q.get("login_password").getBytes(StandardCharsets.UTF_8))){log.accept("PAL login rejected: password-mismatch");c.close(1008,"Authentication failed");return;}
                log.accept("PAL login accepted using direct password");
                active(c,tenant);
            }else{
                byte[] nonce=new byte[24];rng.nextBytes(nonce);String n=Base64.getUrlEncoder().withoutPadding().encodeToString(nonce);
                challenges.put(c,tenant+":"+n);
                c.send(new JSONObject().put("jsonrpc","2.0").put("method","login_password_required").put("params",new JSONObject().put("nonce",n)).toString());
                log.accept("PAL login challenge issued");
            }
        }catch(Exception e){c.close(1008,"Malformed login");}
    }
    private static void reply(WebSocket c,Object id,Object result)throws JSONException{c.send(new JSONObject().put("jsonrpc","2.0").put("id",id).put("result",result).toString());}
    private static void error(WebSocket c,Object id,int code,String msg)throws JSONException{c.send(new JSONObject().put("jsonrpc","2.0").put("id",id).put("error",new JSONObject().put("code",code).put("message",msg)).toString());}
    private String phone(String t,int index){return t+"_"+user+"_phone"+index+"_webphone";}
    private boolean ownPhone(String t,String p){for(int i=1;i<=4;i++)if(phone(t,i).equals(p))return true;return false;}
    private JSONObject config()throws JSONException{
        JSONObject o=new JSONObject().put("version","3.14.5").put("product","GSM Gateway Lab (PAL compatibility profile)").put("webphone.pal.mfa","false").put("webphone.pal.ping_interval","20000").put("sip.wss.port",Integer.toString(getPort()));
        if(phonebook!=null)o.put("webphone.phonebook.personal.editable","true");
        if(uc!=null)o.put("webphone.uc.host",(advertisedHost.isEmpty()?getAddress().getAddress().getHostAddress():advertisedHost)+":"+getPort());
        if(lpc!=null&&!ssid.isEmpty()){
            o.put("webphone.lpc.port",Integer.toString(lpc.port())).put("webphone.lpc.keyhash",spki).put("webphone.lpc.wifi",ssid).put("webphone.lpc.pn","false");
            log.accept("PAL LPC configuration returned; Wi-Fi count="+ssid.split(",").length);
        }
        return o;
    }
    private Object extensions(JSONObject p,String tenant)throws Exception{
        if(!tenant.equals(p.optString("tenant","")))throw new SecurityException();
        JSONArray names=p.optJSONArray("property_names"), users=p.optJSONArray("extension");
        if(names==null||users==null||names.length()>40||users.length()>20)throw new IllegalArgumentException();
        JSONArray out=new JSONArray();
        Map<String,String> contactNames=phonebook==null?Collections.emptyMap():phonebook.names(tenant);
        for(int i=0;i<users.length();i++){
            JSONArray row=new JSONArray();
            if(!user.equals(users.optString(i))){
                // Only expose display names through the same authenticated private account.
                String id=users.optString(i),number;
                try{number=SmsProtocol.peerAddress(SmsProtocol.internalPeer(id));}catch(IllegalArgumentException ex){number=SmsProtocol.identity(id);}
                String name=contactNames.containsKey(SmsProtocol.identity(number))?ContactIdentity.display(contactNames,number):null;
                if(name==null&&sms!=null&&sms.bindOwner(tenant)&&sms.contacts().containsKey(SmsProtocol.thread(number)))name=number;
                for(int j=0;j<names.length();j++)row.put("name".equals(names.getString(j))&&name!=null?name:"");
                out.put(row);continue;}
            for(int j=0;j<names.length();j++){
                String key=names.getString(j);String val="";
                if(key.equals("name"))val="GSM Gateway Lab";
                else if(key.matches("p[1-4]_ptype"))val="Web Phone";
                else if(key.equals("pnumber"))val=phone(tenant,1)+","+phone(tenant,2)+","+phone(tenant,3)+","+phone(tenant,4);
                else if(key.equals("language"))val="en";
                else if(key.equals("phoneappli.enable"))val="false";
                row.put(val);
            }out.put(row);
        }return out;
    }
    private Object push(JSONObject p,String tenant)throws Exception{
        String phone=p.optString("username"),token=p.optString("device_id"),voip=p.optString("device_id_voip"),app=p.optString("application_id");
        if(!ownPhone(tenant,phone)||token.isEmpty()||token.length()>512)throw new SecurityException();
        Object service=p.opt("service_id");
        boolean local="4".equals(String.valueOf(service));
        if(service instanceof JSONArray){JSONArray a=(JSONArray)service;for(int i=0;i<a.length();i++)local|="4".equals(a.optString(i));}
        String command=p.optString("command");
        if("remove".equals(command)){if(local&&lpc!=null)lpc.revoke(phone,token);return true;}
        if(!"set".equals(command)||!local||lpc==null||ssid.isEmpty())throw new UnsupportedOperationException();
        log.accept("PAL LPC registration requested; Wi-Fi count="+ssid.split(",").length);
        if(voip.isEmpty()||voip.length()>512||app.isEmpty()||app.length()>128)throw new IllegalArgumentException();
        lpc.authorize(phone,token,voip,app);return true;
    }
    @Override public void onMessage(WebSocket c,String s){
        if(uc!=null&&uc.has(c)){uc.receive(c,s);return;}
        if(sip.has(c)){sip.receive(c,s);return;}
        Object id=JSONObject.NULL;String method="unknown";
        try{
            JSONObject req=new JSONObject(s);id=req.opt("id");if(id==null)id=JSONObject.NULL;
            if(!"2.0".equals(req.optString("jsonrpc"))||!(id==JSONObject.NULL||id instanceof String||id instanceof Number)){error(c,JSONObject.NULL,-32600,"Invalid request");return;}
            method=req.optString("method");JSONObject p=req.optJSONObject("params");if(p==null)p=new JSONObject();
            String tenant=sessions.get(c);
            if(tenant==null){
                String challenge=challenges.remove(c);
                if(challenge==null||!"login".equals(method)){log.accept("PAL login rejected: missing challenge or unexpected method");c.close(1008,"Authentication required");return;}
                int split=challenge.indexOf(':');tenant=challenge.substring(0,split);String nonce=challenge.substring(split+1);
                String expected=md5((user+":"+nonce+":"+md5(password)).getBytes(StandardCharsets.UTF_8));
                if(!LpcServer.constant(expected,p.optString("login_password"))){log.accept("PAL login rejected: invalid nonce proof");c.close(1008,"Authentication failed");return;}
                reply(c,id,true);log.accept("PAL login proof accepted");active(c,tenant);return;
            }
            log.accept("PAL RPC: "+(KNOWN.contains(method)?method:"unknown"));
            Object result;
            switch(method){
                case "getProductInfo":result=config();break;
                case "ping":result=true;break;
                case "createAuthHeader":String target=p.optString("username");if(!ownPhone(tenant,target))throw new SecurityException();result=sip.issue(target);log.accept("SIP access grant issued");break;
                case "getExtensionProperties":result=extensions(p,tenant);break;
                case "getExtensions":case "getVoicemails":result=new JSONArray();break;
                case "getPhonebooks":result=phonebook==null?new JSONArray():phonebook.books(tenant);break;
                case "getContactList":result=phonebook==null?new JSONArray():phonebook.list(tenant,p);break;
                case "getContact":if(phonebook==null)throw new UnsupportedOperationException();result=phonebook.get(tenant,p);break;
                case "setContact":{
                    if(phonebook==null)throw new UnsupportedOperationException();
                    JSONObject saved=phonebook.set(tenant,p);result=saved;log.accept("PAL private contact saved");
                    if(sms!=null)try{
                        if(sms.bindOwner(tenant)){
                            JSONObject info=saved.getJSONObject("info");
                            for(String number:PrivatePhonebook.numbers(info))smsDirectoryChanged(sms.addRecipient(number));
                        }
                    }catch(Exception e){log.accept("Phonebook SMS directory sync unavailable");}
                    if(uc!=null)uc.refreshNames();
                    break;}
                case "deleteContact":if(phonebook==null)throw new UnsupportedOperationException();result=phonebook.delete(tenant,p);if(uc!=null)uc.refreshNames();break;
                case "pnmanage":result=push(p,tenant);break;
                default:throw new UnsupportedOperationException();
            }
            if(id!=JSONObject.NULL)reply(c,id,result);
        }catch(SecurityException e){log.accept("PAL RPC denied: "+method);try{error(c,id,-32001,"Access denied");}catch(Exception ignored){}}
        catch(UnsupportedOperationException e){try{error(c,id,-32601,"Not implemented by GSM Gateway Lab");}catch(Exception ignored){}}
        catch(Exception e){try{error(c,id,-32602,"Invalid request or parameters");}catch(Exception ignored){}}
    }
    public void configureGrantKey(byte[] secret){sip.configureGrantKey(SipGrantCodec.scopedKey(secret,user,new String(password,StandardCharsets.UTF_8),spki));}
    public void configureMedia(LabMedia.Factory factory){sip.configure(factory,advertisedHost.isEmpty()?getAddress().getAddress().getHostAddress():advertisedHost);}
    public void configureGsm(GsmControl control,LabMedia.Factory factory){sip.configureGsm(control,factory);}
    public void cellularState(String id,int state){sip.gsmState(id,state);}
    public boolean lpcConnected(){return lpc!=null&&lpc.connected();}
    public void restoreLpcTenant(String tenant){if(tenant!=null)lastTenant=tenant;}
    public boolean cellularIncoming(String id,String caller){
        // Foreground and locked iPhone share one real call ID; no synthetic periodic notifications.
        String p=lpc==null?null:lpc.authorizedPhone();String tenant=lastTenant;
        String safe=ContactIdentity.callerNumber(caller);
        if(p==null||!ownPhone(tenant,p)||!lpc.connected())return sip.gsmIncoming(id,safe);
        String pn=UUID.randomUUID().toString().replace("-","");
        String name=identities.callName(tenant,safe);
        if(!sip.beginWake(id,safe,p,pn,name))return false;
        // Keep socket I/O off Android main/Telecom thread.
        try{wakeWorker.execute(()->{try{if(!sip.wakeStillRelevant(id,pn)){log.accept("LPC wake skipped: cellular call no longer awaiting wake");return;}if(!lpc.wakeCall(p,user,tenant,safe,name,pn,advertisedHost.isEmpty()?getAddress().getAddress().getHostAddress():advertisedHost,getPort(),sip.issue(p)))log.accept("LPC wake unavailable; trying registered SIP");sip.tryWakeNow(p);}catch(Exception e){log.accept("LPC wake failed; trying registered SIP");sip.tryWakeNow(p);}});return true;}catch(RejectedExecutionException e){sip.abandonWake(id);return false;}
    }
    public boolean hangupLabOnly(){return sip.labHangup();}
    public boolean hasMainRegistration(){return sip.hasMainRegistration();}
    public boolean answerAudio(){return sip.answer();}
    public boolean dialAudio(){return sip.dial();}
    public boolean hangupAudio(){return sip.hangup();}
    public void shutdownMedia(){wakeWorker.shutdownNow();if(uc!=null)uc.shutdown();sip.shutdown();}
    public boolean sendTest(boolean call)throws Exception{return lpc!=null&&lpc.sendTest(call,user,lastTenant,advertisedHost.isEmpty()?getAddress().getAddress().getHostAddress():advertisedHost,getPort());}
    @Override public void onMessage(WebSocket c,java.nio.ByteBuffer b){c.close(1003,"Text only");}
    @Override public void onClose(WebSocket c,int code,String reason,boolean remote){if(uc!=null&&uc.has(c)){uc.close(c);log.accept("UC session closed: "+code+" initiator="+(remote?"peer":"local"));return;}boolean wasSip=sip.has(c);sip.close(c);sessions.remove(c);challenges.remove(c);String safe=Arrays.asList("SIP authentication failed","Invalid SIP connection","Unsupported path","Authentication failed","Malformed login","Authentication required","Invalid SIP request","SIP authentication required").contains(reason)?reason:"";log.accept((wasSip?"SIP":"PAL/WSS")+" session closed: "+code+" initiator="+(remote?"peer":"local")+(safe.isEmpty()?"":" ("+safe+")"));}
    @Override public void onError(WebSocket c,Exception e){if(c==null)listenerFailed=true;log.accept("PAL transport error: "+e.getClass().getSimpleName());}
}
