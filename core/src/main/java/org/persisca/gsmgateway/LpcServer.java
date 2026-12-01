package org.persisca.gsmgateway;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import javax.net.ssl.*;
import org.json.*;

/** Local Push protocol lab. No cloud requests. Only PAL-authorized token pairs may register. */
public final class LpcServer implements AutoCloseable {
    private static final int MAX = 65536;
    private final SSLServerSocket listener;
    private volatile LanPolicy lanPolicy;
    void restrictLan(LanPolicy p){lanPolicy=p;}
    private final Consumer<String> log;
    private final ExecutorService workers = Executors.newFixedThreadPool(4);
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private final Set<SSLSocket> sockets = ConcurrentHashMap.newKeySet();
    private final AtomicLong ids = new AtomicLong(1);
    private volatile Registration registration;
    private volatile Peer peer;
    private volatile boolean closed;
    private static final long HEARTBEAT_INTERVAL_MS=10000, HEARTBEAT_TIMEOUT_MS=40000;
    private volatile long lastAckLog;
    public boolean connected(){Peer p=peer;return !closed&&p!=null&&!p.socket.isClosed();}
    public interface RegistrationStore{void save(String phone,String token,String voip,String appid)throws Exception;void clear()throws Exception;}
    private RegistrationStore store;
    public synchronized void restoreAuthorization(RegistrationStore s,String phone,String token,String voip,String appid){store=s;if(phone!=null&&token!=null&&voip!=null&&appid!=null)registration=new Registration(phone,token,voip,appid);}
    public synchronized String authorizedPhone(){return registration==null?null:registration.phone;}
    private static final class Registration {
        final String phone, token, voip, appid;
        Registration(String p,String t,String v,String a){phone=p;token=t;voip=v;appid=a;}
        boolean matches(JSONObject u){
            return constant(token+"$pn-gw@"+phone,u.optString("uuid")) &&
                constant(voip+"$pn-gw@"+phone+"@voip",u.optString("uuid2")) &&
                phone.equals(u.optString("deviceName")) && appid.equals(u.optString("appid"));
        }
    }
    static boolean constant(String a,String b){return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8),b.getBytes(StandardCharsets.UTF_8));}
    public LpcServer(InetAddress addr,int port,SSLContext tls,Consumer<String> logger)throws IOException{
        log=logger;
        listener=(SSLServerSocket)tls.getServerSocketFactory().createServerSocket();
        try {listener.setReuseAddress(true);listener.bind(new InetSocketAddress(addr,port),8);}
        catch(IOException e){listener.close();throw e;}
        List<String> protocols=Arrays.asList(listener.getSupportedProtocols());
        listener.setEnabledProtocols(protocols.contains("TLSv1.3")?new String[]{"TLSv1.3","TLSv1.2"}:new String[]{"TLSv1.2"});
    }
    public int port(){return listener.getLocalPort();}
    public void start(){
        workers.execute(()->{
            log.accept("LPC TLS listener ready on "+port());
            while(!closed){try{
                SSLSocket s=(SSLSocket)listener.accept();
                if(lanPolicy!=null&&!lanPolicy.allows(s.getInetAddress())){s.close();log.accept("LAN security: nonlocal LPC peer rejected");continue;}
                if(sockets.size()>=3){s.close();continue;}
                sockets.add(s);workers.execute(()->serve(s));
            }catch(IOException|RejectedExecutionException e){if(!closed)log.accept("LPC accept failed");}}
        });
        scheduler.scheduleAtFixedRate(()->{
            Peer p=peer;if(p==null)return;
            try{
                long now=System.nanoTime()/1000000L;
                synchronized(p){
                    if(p.awaitingHeartbeat!=0&&now-p.lastHeartbeatAck>=HEARTBEAT_TIMEOUT_MS){p.socket.close();log.accept("LPC heartbeat ACK timeout (40s grace)");return;}
                    long id=nextId();p.heartbeats.add(id);while(p.heartbeats.size()>5)p.heartbeats.remove(p.heartbeats.iterator().next());
                    p.awaitingHeartbeat=id;p.send(request(id,4,new JSONObject().put("count",id)));
                }
            }catch(Exception e){try{p.socket.close();}catch(IOException ignored){}}
        },1,HEARTBEAT_INTERVAL_MS,TimeUnit.MILLISECONDS);
    }
    public synchronized void authorize(String phone,String token,String voip,String appid)throws Exception{
        Registration r=new Registration(phone,token,voip,appid);
        Registration old=registration;
        if(old!=null && constant(old.phone,phone)&&constant(old.token,token)&&constant(old.voip,voip)&&old.appid.equals(appid))return;
        if(store!=null)store.save(phone,token,voip,appid);
        registration=r;disconnectPeer();log.accept("LPC token pair authorized by PAL");
    }
    public synchronized void revoke(String phone,String token)throws Exception{
        Registration r=registration;
        if(r!=null && r.phone.equals(phone)&&constant(r.token,token)){if(store!=null)store.clear();registration=null;disconnectPeer();log.accept("LPC authorization removed");}
    }
    private void disconnectPeer(){Peer p=peer;peer=null;if(p!=null)try{p.socket.close();}catch(IOException ignored){}}
    private long nextId(){return ids.getAndUpdate(x->x>=0xfffffffeL?1:x+1);}
    static JSONObject request(long id,int key,JSONObject value)throws JSONException{
        return new JSONObject().put("command","request").put("requestIdentifier",id).put("payload",
            new JSONObject().put("codingKey",key).put("data",Base64.getEncoder().encodeToString(value.toString().getBytes(StandardCharsets.UTF_8))));
    }
    static JSONObject ack(long id)throws JSONException{return new JSONObject().put("command","acknowledge").put("requestIdentifier",id);}
    static JSONObject read(DataInputStream in)throws Exception{
        int size=Integer.reverseBytes(in.readInt());
        if(size<2||size>MAX)throw new IOException("Invalid LPC frame length");
        byte[] b=new byte[size];in.readFully(b);return new JSONObject(new String(b,StandardCharsets.UTF_8));
    }
    static void write(DataOutputStream out,JSONObject obj)throws IOException{
        byte[] b=obj.toString().getBytes(StandardCharsets.UTF_8);
        if(b.length>MAX)throw new IOException("Frame too large");
        out.writeInt(Integer.reverseBytes(b.length));out.write(b);out.flush();
    }
    private final class Peer{
        final SSLSocket socket;final DataOutputStream out;final JSONObject identity;
        volatile long awaitingHeartbeat, awaitingTest;
        final LinkedHashSet<Long> heartbeats=new LinkedHashSet<>();long lastHeartbeatAck=System.nanoTime()/1000000L;volatile String testKind="";
        Peer(SSLSocket s,JSONObject u)throws IOException{socket=s;out=new DataOutputStream(s.getOutputStream());identity=u;}
        synchronized void send(JSONObject o)throws IOException{write(out,o);}
    }
    private void serve(SSLSocket s){
        Peer current=null;
        try{
            s.setSoTimeout(12000);s.startHandshake();
            DataInputStream in=new DataInputStream(s.getInputStream());
            JSONObject first=read(in);JSONObject payload=first.getJSONObject("payload");
            long id=first.getLong("requestIdentifier");
            if(id<0||id>0xffffffffL||!"request".equals(first.getString("command"))||payload.getInt("codingKey")!=1)throw new IOException("Registration required");
            JSONObject identity=new JSONObject(new String(Base64.getDecoder().decode(payload.getString("data")),StandardCharsets.UTF_8));
            // Client can start extension just before pnmanage(set). Wait for authenticated PAL registration.
            for(int i=0;i<60&&!closed;i++){
                Registration r=registration;
                if(r!=null&&r.matches(identity))break;
                Thread.sleep(100);
            }
            synchronized(this){
                Registration r=registration;
                if(closed||r==null||!r.matches(identity))throw new SecurityException("LPC identity not authorized");
                disconnectPeer();current=new Peer(s,identity);current.send(ack(id));peer=current;
            }
            log.accept("LPC device registered and acknowledged");
            s.setKeepAlive(true);s.setTcpNoDelay(true);s.setSoTimeout(50000);
            while(!closed){
                JSONObject msg=read(in);long rid=msg.getLong("requestIdentifier");
                if(rid<0||rid>0xffffffffL)throw new IOException("Invalid request id");
                String command=msg.getString("command");
                if("acknowledge".equals(command)){
                    boolean heartbeatAck=false; synchronized(current){if(current.heartbeats.remove(rid)){heartbeatAck=true;current.lastHeartbeatAck=System.nanoTime()/1000000L;current.awaitingHeartbeat=0;}}
                    if(heartbeatAck){long now=System.nanoTime()/1000000L;if(now-lastAckLog>=60000){lastAckLog=now;log.accept("LPC heartbeat ACK received; background channel alive");}}
                    else if(rid==current.awaitingTest){current.awaitingTest=0;log.accept("LPC "+current.testKind+" ACK received (not proof of UI delivery)");}
                }else if("request".equals(command)){
                    JSONObject p=msg.getJSONObject("payload");
                    if(p.getInt("codingKey")==1){JSONObject again=new JSONObject(new String(Base64.getDecoder().decode(p.getString("data")),StandardCharsets.UTF_8));Registration r=registration;if(r==null||!r.matches(again))throw new SecurityException("LPC identity not authorized");}else if(p.getInt("codingKey")!=4)throw new IOException("Unsupported LPC client request");
                    current.send(ack(rid));
                }else throw new IOException("Unknown LPC command");
            }
        }catch(Exception e){if(!closed)log.accept("LPC session ended: "+e.getClass().getSimpleName());}
        finally{ synchronized(this){if(peer==current)peer=null;}sockets.remove(s);try{s.close();}catch(IOException ignored){} }
    }
    /** Existing authenticated LPC channel, real SMS notification. No call marker. */
    public synchronized boolean hasSmsPeer(String account,String tenant){
        Registration r=registration;return peer!=null&&!peer.socket.isClosed()&&r!=null&&!closed&&r.phone.matches(java.util.regex.Pattern.quote(tenant+"_"+account+"_phone")+"[1-4]_webphone");
    }
    public synchronized boolean sendSmsNotice(String account,String tenant,long messageId,String thread,String name,String host,int port,String body)throws Exception{
        Peer p=peer;if(!hasSmsPeer(account,tenant)||p==null)return false;
        String bounded=body.length()>500?body.substring(0,500)+"…":body;
        JSONObject sender=new JSONObject().put("uuid",thread).put("uuid2",thread).put("deviceName",name).put("appid","org.persisca.gsmgateway");
        JSONObject custom=new JSONObject().put("senderUserId",thread).put("senderUserName",name).put("threadId",thread).put("tenant",tenant).put("to",account).put("host",host).put("pbxPort",Integer.toString(port)).put("body",bounded).put("messageId",Long.toString(messageId));
        JSONObject msg=new JSONObject().put("routing",new JSONObject().put("sender",sender).put("receiver",p.identity)).put("message",bounded).put("custom",custom);
        p.send(request(nextId(),3,msg));return true;
    }
    /** Send an actual incoming call wakeup, correlated with the future INVITE. */
    public synchronized boolean wakeCall(String phone,String account,String tenant,String caller,String pnId,String host,int port,String grant)throws Exception{return wakeCall(phone,account,tenant,caller,caller,pnId,host,port,grant);}
    public synchronized boolean wakeCall(String phone,String account,String tenant,String caller,String displayName,String pnId,String host,int port,String grant)throws Exception{
        Peer p=peer;Registration r=registration;if(p==null||closed||r==null||!r.phone.equals(phone))return false;
        JSONObject sender=new JSONObject().put("uuid","gsm-gateway").put("uuid2","gsm-gateway").put("deviceName","GSM Gateway").put("appid","org.persisca.gsmgateway");
        JSONObject custom=callPayload(phone,account,tenant,caller,displayName,pnId,host,port,grant);
        JSONObject msg=new JSONObject().put("routing",new JSONObject().put("sender",sender).put("receiver",p.identity)).put("message","Incoming SIM call").put("custom",custom);
        p.send(request(nextId(),3,msg));log.accept("LPC real incoming call wake sent");return true;
    }
    static JSONObject callPayload(String phone,String account,String tenant,String caller,String displayName,String pnId,String host,int port,String grant)throws JSONException{
        String safe=ContactIdentity.callerNumber(caller);
        String name="anonymous".equals(safe)?safe:ContactIdentity.cleanName(displayName);
        if(name.isEmpty())name=safe;
        return new JSONObject().put("x_pn-id",pnId).put("x_from",safe).put("x_displayname",name).put("x_to",account).put("x_tenant",tenant).put("x_host",host).put("pbxPort",Integer.toString(port)).put("x_port",Integer.toString(port)).put("x_phone.id",phone).put("x_auth",grant).put("x_sip.wss.port",Integer.toString(port));
    }
    public synchronized boolean sendTest(boolean call,String account,String tenant,String host,int wssPort)throws Exception{
        Peer p=peer;if(p==null||closed)return false;
        if(p.awaitingTest!=0){log.accept("Previous test ACK pending; reconnect if necessary");return false;}
        JSONObject sender=new JSONObject().put("uuid","gsm-gateway-lab").put("uuid2","gsm-gateway-lab").put("deviceName","GSM Gateway Lab").put("appid","org.persisca.gsmgateway");
        JSONObject custom=new JSONObject().put("senderUserName","GSM Gateway Lab");
        String message="Local Push test — no SMS was sent.";
        if(call){
            message="Local Push test — no GSM call or audio.";
            custom.put("x_pn-id",UUID.randomUUID().toString()).put("x_from","1000").put("x_displayname","GSM Gateway Lab TEST")
                .put("x_to",account).put("x_tenant",tenant).put("x_host",host).put("x_port",Integer.toString(wssPort));
        }
        JSONObject body=new JSONObject().put("routing",new JSONObject().put("sender",sender).put("receiver",p.identity))
            .put("message",message).put("custom",custom);
        long id=nextId();p.awaitingTest=id;p.testKind=call?"call test":"message test";
        try{p.send(request(id,3,body));}catch(IOException e){p.awaitingTest=0;throw e;}
        log.accept("LPC "+p.testKind+" frame sent; check iPhone screen");
        return true;
    }
    @Override public synchronized void close(){
        closed=true;registration=null;disconnectPeer();try{listener.close();}catch(IOException ignored){}
        for(SSLSocket s:sockets)try{s.close();}catch(IOException ignored){}
        scheduler.shutdownNow();workers.shutdownNow();
    }
}
