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
    private volatile SSLServerSocket listener;
    private final Object listenerGuard=new Object();
    private final InetAddress bindAddress;
    private final SSLContext tlsContext;
    private final int bindPort;
    private final AtomicLong listenerRecoveries=new AtomicLong();
    private final java.util.concurrent.atomic.AtomicBoolean started=new java.util.concurrent.atomic.AtomicBoolean();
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
    private static final long HEARTBEAT_INTERVAL_MS=10000;
    private final ScheduledExecutorService watchdog=Executors.newSingleThreadScheduledExecutor();
    private static final AtomicLong sessionIds=new AtomicLong();
    private final AtomicLong recoveries=new AtomicLong();
    private volatile long lastWakeRecovery=Long.MIN_VALUE;
    private static long now(){return System.nanoTime()/1000000L;}
    public boolean connected(){Peer p=peer;return !closed&&p!=null&&!p.retiring.get()&&!p.socket.isClosed();}
    public boolean listenerHealthy(){SSLServerSocket s=listener;return !closed&&s!=null&&!s.isClosed()&&s.isBound();}
    public String healthSummary(){Peer p=peer;LpcWakeObservation w=p==null?null:p.wake;
        return (listenerHealthy()?"Listener ready":"Listener recovering")+"; rebinds "+listenerRecoveries.get()+"\n"+
            (p==null?"LPC waiting for iPhone":"LPC session "+p.id+"; "+p.health.summary(now()))+
            "; recoveries "+recoveries.get()+(w==null?"":"\nLast wake: "+w.summary()+"; UI unverified");}
    private void reportWake(Peer p,LpcWakeObservation w,String result){
        if(result!=null)log.accept("LPC session "+p.id+" wake result id="+w.requestId+": "+result+" (UI unverified)");
    }
    void sipRegistrationObserved(String phone){
        Peer p=peer;LpcWakeObservation w=p==null?null:p.wake;
        if(w!=null)reportWake(p,w,w.registered(phone,now()));
    }
    void sipResponseObserved(String pnId,int code){
        Peer p=peer;LpcWakeObservation w=p==null?null:p.wake;
        if(w!=null&&pnId!=null)reportWake(p,w,w.response(pnId,code,now()));
    }
    private void recover(Peer p,String reason){
        if(closed||p==null||peer!=p||!p.retiring.compareAndSet(false,true))return;
        recoveries.incrementAndGet();log.accept("LPC session "+p.id+" automatic recovery: "+reason+"; waiting for iOS reconnect");
        // Do not wait on the write monitor or the service executor.
        try{p.socket.close();}catch(IOException ignored){}
    }
    void recoverWake(String pnId){
        try{watchdog.execute(()->{
            Peer p=peer;long n=now();
            if(p==null||!Objects.equals(p.lastWakePn,pnId))return;
            if((lastWakeRecovery!=Long.MIN_VALUE&&n-lastWakeRecovery<60000)||p.health.pendingNotice()){
                log.accept("LPC session "+p.id+" wake recovery deferred: cooldown or pending notification");return;
            }
            lastWakeRecovery=n;recover(p,"call wake had no SIP progress (UI unverified)");
        });}catch(RejectedExecutionException ignored){}
    }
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
        log=logger;bindAddress=addr;tlsContext=tls;
        listener=openListener(port);bindPort=listener.getLocalPort();
    }
    private SSLServerSocket openListener(int port)throws IOException{
        SSLServerSocket s=(SSLServerSocket)tlsContext.getServerSocketFactory().createServerSocket();
        try{
            s.setReuseAddress(true);s.bind(new InetSocketAddress(bindAddress,port),8);
            List<String> protocols=Arrays.asList(s.getSupportedProtocols());
            s.setEnabledProtocols(protocols.contains("TLSv1.3")?new String[]{"TLSv1.3","TLSv1.2"}:new String[]{"TLSv1.2"});
            return s;
        }catch(IOException|RuntimeException e){try{s.close();}catch(IOException ignored){}throw e;}
    }
    public int port(){return bindPort;}
    private void closeListener(SSLServerSocket expected){
        synchronized(listenerGuard){
            if(listener==expected)listener=null;
            if(expected!=null)try{expected.close();}catch(IOException ignored){}
        }
    }
    private void acceptLoop(){
        LpcRetryBackoff backoff=new LpcRetryBackoff();
        log.accept("LPC TLS listener ready on "+port());
        while(!closed){
            SSLServerSocket s=listener;
            try{
                if(s==null){
                    SSLServerSocket replacement=openListener(bindPort);
                    synchronized(listenerGuard){
                        if(closed){replacement.close();return;}
                        listener=replacement;s=replacement;
                    }
                    listenerRecoveries.incrementAndGet();
                    log.accept("LPC TLS listener rebound on "+port()+"; authorization retained");
                }
                SSLSocket client=(SSLSocket)s.accept();backoff.reset();
                if(closed){client.close();return;}
                try{
                    if(lanPolicy!=null&&!lanPolicy.allows(client.getInetAddress())){client.close();log.accept("LAN security: nonlocal LPC peer rejected");continue;}
                    if(sockets.size()>=3){client.close();continue;}
                    sockets.add(client);workers.execute(()->serve(client));
                }catch(IOException|RejectedExecutionException e){
                    sockets.remove(client);try{client.close();}catch(IOException ignored){}
                    if(!closed)log.accept("LPC accepted peer setup failed: "+e.getClass().getSimpleName());
                }
            }catch(IOException|RuntimeException e){
                if(closed)return;
                closeListener(s);long delay=backoff.next();
                log.accept("LPC listener fault: "+e.getClass().getSimpleName()+"; automatic rebind in "+delay+"ms");
                try{Thread.sleep(delay);}catch(InterruptedException x){Thread.currentThread().interrupt();return;}
            }
        }
    }
    public void start(){
        if(closed||!started.compareAndSet(false,true))return;
        workers.execute(this::acceptLoop);
        scheduler.scheduleAtFixedRate(()->{
            Peer p=peer;if(p==null||p.retiring.get())return;
            try{
                long id=nextId();p.sendTracked(id,"heartbeat",request(id,4,new JSONObject().put("count",id)));
            }catch(Exception e){recover(p,"heartbeat write failed");}
        },1,HEARTBEAT_INTERVAL_MS,TimeUnit.MILLISECONDS);
        watchdog.scheduleWithFixedDelay(()->{
            Peer p=peer;if(p==null||closed||p.retiring.get())return;
            String failure=p.health.failure(now());
            if(failure!=null){recover(p,failure);return;}
            LpcWakeObservation w=p.wake;
            if(w!=null){String result=w.expire(now());if(result!=null){reportWake(p,w,result);recoverWake(w.pnId);}}
        },1,1,TimeUnit.SECONDS);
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
    private void disconnectPeer(){Peer p=peer;peer=null;if(p!=null){LpcWakeObservation w=p.wake;if(w!=null)reportWake(p,w,w.finish("session replaced or stopped",now()));try{p.socket.close();}catch(IOException ignored){}}}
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
        final long id=sessionIds.incrementAndGet();
        final LpcHealth health=new LpcHealth(now());
        final java.util.concurrent.atomic.AtomicBoolean retiring=new java.util.concurrent.atomic.AtomicBoolean();
        volatile long awaitingTest;volatile String lastWakePn;volatile LpcWakeObservation wake;
        final java.util.concurrent.locks.ReentrantLock writeLock=new java.util.concurrent.locks.ReentrantLock();
        Peer(SSLSocket s,JSONObject u)throws IOException{socket=s;out=new DataOutputStream(s.getOutputStream());identity=u;}
        void send(JSONObject o)throws IOException{
            boolean locked=false;
            try{
                locked=writeLock.tryLock(3,TimeUnit.SECONDS);
                if(!locked||retiring.get()||socket.isClosed())throw new IOException("LPC write unavailable");
                health.beforeWrite(now());try{write(out,o);}finally{health.afterWrite();}
            }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("LPC write interrupted",e);}
            finally{if(locked)writeLock.unlock();}
        }
        void sendTracked(long rid,String kind,JSONObject o)throws IOException{
            if(!health.track(rid,kind,now())){recover(this,"pending request limit");throw new IOException("LPC request limit");}
            try{send(o);}catch(IOException e){health.discard(rid);recover(this,"tracked write failed");throw e;}
            if(!"heartbeat".equals(kind))log.accept("LPC session "+id+" "+kind+" submitted id="+rid);
        }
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
            log.accept("LPC device registered and acknowledged; session "+current.id);
            s.setKeepAlive(true);s.setTcpNoDelay(true);s.setSoTimeout(50000);
            while(!closed){
                JSONObject msg=read(in);long rid=msg.getLong("requestIdentifier");
                if(rid<0||rid>0xffffffffL)throw new IOException("Invalid request id");
                String command=msg.getString("command");
                if("acknowledge".equals(command)){
                    long n=now();LpcHealth.Pending ack=current.health.ack(rid,n);
                    if(ack!=null){
                        if(rid==current.awaitingTest)current.awaitingTest=0;
                        log.accept("LPC session "+current.id+" "+ack.kind+" ACK id="+rid+" RTT="+Math.max(0,n-ack.at)+"ms (protocol only; UI unverified)");
                    }
                }else if("request".equals(command)){
                    JSONObject p=msg.getJSONObject("payload");
                    if(p.getInt("codingKey")==1){JSONObject again=new JSONObject(new String(Base64.getDecoder().decode(p.getString("data")),StandardCharsets.UTF_8));Registration r=registration;if(r==null||!r.matches(again))throw new SecurityException("LPC identity not authorized");}else if(p.getInt("codingKey")!=4)throw new IOException("Unsupported LPC client request");
                    current.send(ack(rid));
                }else throw new IOException("Unknown LPC command");
            }
        }catch(Exception e){if(!closed)log.accept("LPC session ended"+(current==null?" before registration":" id="+current.id)+": "+e.getClass().getSimpleName());}
        finally{if(current!=null){LpcWakeObservation w=current.wake;if(w!=null)reportWake(current,w,w.finish("session ended before SIP evidence",now()));}
            synchronized(this){if(peer==current)peer=null;}sockets.remove(s);try{s.close();}catch(IOException ignored){} }
    }
    /** Existing authenticated LPC channel, real SMS notification. No call marker. */
    public synchronized boolean hasSmsPeer(String account,String tenant){
        Registration r=registration;return connected()&&r!=null&&r.phone.matches(java.util.regex.Pattern.quote(tenant+"_"+account+"_phone")+"[1-4]_webphone");
    }
    public synchronized boolean sendSmsNotice(String account,String tenant,long messageId,String thread,String name,String host,int port,String body)throws Exception{
        Peer p=peer;if(!hasSmsPeer(account,tenant)||p==null)return false;
        String bounded=body.length()>500?body.substring(0,500)+"…":body;
        JSONObject sender=new JSONObject().put("uuid",thread).put("uuid2",thread).put("deviceName",name).put("appid","org.persisca.gsmgateway");
        JSONObject custom=new JSONObject().put("senderUserId",thread).put("senderUserName",name).put("threadId",thread).put("tenant",tenant).put("to",account).put("host",host).put("pbxPort",Integer.toString(port)).put("body",bounded).put("messageId",Long.toString(messageId));
        JSONObject msg=new JSONObject().put("routing",new JSONObject().put("sender",sender).put("receiver",p.identity)).put("message",bounded).put("custom",custom);
        long rid=nextId();p.sendTracked(rid,"SMS",request(rid,3,msg));return true;
    }
    /** Send an actual incoming call wakeup, correlated with the future INVITE. */
    public synchronized boolean wakeCall(String phone,String account,String tenant,String caller,String pnId,String host,int port,String grant)throws Exception{return wakeCall(phone,account,tenant,caller,caller,pnId,host,port,grant);}
    public synchronized boolean wakeCall(String phone,String account,String tenant,String caller,String displayName,String pnId,String host,int port,String grant)throws Exception{
        Peer p=peer;Registration r=registration;if(p==null||!connected()||r==null||!r.phone.equals(phone))return false;
        JSONObject sender=new JSONObject().put("uuid","gsm-gateway").put("uuid2","gsm-gateway").put("deviceName","GSM Gateway").put("appid","org.persisca.gsmgateway");
        JSONObject custom=callPayload(phone,account,tenant,caller,displayName,pnId,host,port,grant);
        JSONObject msg=new JSONObject().put("routing",new JSONObject().put("sender",sender).put("receiver",p.identity)).put("message","Incoming SIM call").put("custom",custom);
        long rid=nextId();LpcWakeObservation old=p.wake;
        if(old!=null)reportWake(p,old,old.finish("superseded by newer wake",now()));
        LpcWakeObservation w=new LpcWakeObservation(phone,pnId,rid,now());p.lastWakePn=pnId;p.wake=w;
        try{p.sendTracked(rid,"call wake",request(rid,3,msg));}catch(Exception e){reportWake(p,w,w.finish("wake write failed",now()));throw e;}
        log.accept("LPC real incoming call wake sent");return true;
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
        long id=nextId();p.awaitingTest=id;String kind=call?"call test":"message test";
        try{p.sendTracked(id,kind,request(id,3,body));}catch(IOException e){p.awaitingTest=0;throw e;}
        log.accept("LPC "+kind+" frame sent; check iPhone screen");
        return true;
    }
    @Override public synchronized void close(){
        closed=true;registration=null;closeListener(listener);disconnectPeer();
        for(SSLSocket s:sockets)try{s.close();}catch(IOException ignored){}
        scheduler.shutdownNow();watchdog.shutdownNow();workers.shutdownNow();
    }
}
