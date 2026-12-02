package org.persisca.gsmgateway;

import android.app.*;
import android.content.*;
import android.os.*;
import android.net.wifi.WifiManager;
import android.content.pm.ServiceInfo;
import java.net.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import javax.jmdns.*;

public final class GatewayService extends Service {
    static final String START="org.persisca.gsmgateway.START",STOP="org.persisca.gsmgateway.STOP",BOOT="org.persisca.gsmgateway.BOOT";
    private static final String CHANNEL="gateway-running";
    static volatile GatewayService current;
    static volatile String status="Stopped",address="",endpoint="",lpcHealth="LPC stopped";
    static volatile boolean running,stopping,registered,smsConnected,lpcConnected,cpuLocked,wifiLocked,firewallActive;
    static volatile String securityStatus="LAN policy ready; system firewall not verified";
    private WifiManager.WifiLock wifiLock;private RootLanFirewall firewall;private LanPolicy boundPolicy;private long firewallCheck;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private volatile boolean ending,busy;
    private GatewayConfig cfg;private PalProbe.Identity identity;
    private volatile ContactAutoSync contactsSync;
    private LocalAvatars avatars;private volatile PalProbe pal;private LpcServer lpc;private JmDNS mdns;private WifiManager.MulticastLock multicast;private PowerManager.WakeLock wake;
    private InetAddress bound;private android.net.Network boundWifi;private boolean boundHotspot;private long boundAt;private boolean reachabilityReported;private CellularController cellular;
    private final Runnable tick=new Runnable(){public void run(){if(ending)return;if(!busy){busy=true;io.execute(()->{try{reconcile();}catch(Exception e){log("Network/listener error: "+e.getClass().getSimpleName());state("Waiting for LAN / retrying");}finally{busy=false;}});}main.postDelayed(this,4000);}};
    @Override public IBinder onBind(Intent i){return null;}
    @Override public void onCreate(){super.onCreate();current=this;cellular=new CellularController(this,this::log);}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i!=null&&STOP.equals(i.getAction())){stopRequested();return START_NOT_STICKY;}
        SettingsVault prefs=new SettingsVault(this);boolean recover=prefs.prefs.getBoolean("serviceRecovery",false);
        if(running||stopping)return recover?START_STICKY:START_NOT_STICKY;
        boolean boot=i!=null&&BOOT.equals(i.getAction()),restored=i==null;
        if(restored&&(!recover||!prefs.prefs.getBoolean("gatewayWanted",false))){stopSelf();return START_NOT_STICKY;}
        if(boot&&(!prefs.prefs.getBoolean("bootStart",false)||!prefs.prefs.getBoolean("gatewayWanted",false))){stopSelf();return START_NOT_STICKY;}
        if(restored&&(Build.VERSION.SDK_INT>=34||!prefs.prefs.getBoolean("gsmPilot",false)||prefs.prefs.getInt("gsmAudio",0)==0)){BootReceiver.remind(this);stopSelf();return START_NOT_STICKY;}
        boolean useMic=!boot&&!restored;
        try{
            NotificationManager nm=getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Gateway running",NotificationManager.IMPORTANCE_LOW));
            startForeground(6200,notification("Starting…"),ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE|(useMic&&checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED?ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE:0));
        }catch(Exception e){log("Foreground service start denied: "+e.getClass().getSimpleName());if(boot||restored)BootReceiver.remind(this);stopSelf();return START_NOT_STICKY;}
        running=true;stopping=false;ending=false;state("Starting");busy=true;
        prefs.prefs.edit().putBoolean("gatewayWanted",true).commit();getSystemService(NotificationManager.class).cancel(6201);
        io.execute(()->{
            try{
                cfg=GatewayConfig.load(this);
                if(cfg.cellular&&(!CellularController.roleHeld(this)||checkSelfPermission(android.Manifest.permission.CALL_PHONE)!=android.content.pm.PackageManager.PERMISSION_GRANTED||checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE)!=android.content.pm.PackageManager.PERMISSION_GRANTED))throw new IllegalStateException("Phone role and permissions required");
                if(cfg.backend==2&&cfg.cellular&&(!Build.DEVICE.equalsIgnoreCase("j7velte")||Build.VERSION.SDK_INT>32))throw new IllegalStateException("Exynos requires J7 Core Android 11–12");
                if(ending)return;
                char[] pw=cfg.certificatePassword.toCharArray();
                try(InputStream in=cfg.generated?new FileInputStream(LocalIdentity.p12(this)):getContentResolver().openInputStream(android.net.Uri.parse(cfg.certificateUri))){
                    if(in==null)throw new IOException("TLS identity unavailable");identity=PalProbe.identity(in,pw);
                }finally{Arrays.fill(pw,'\0');}
                if(!cfg.host.isEmpty()&&!identity.matchesHost(cfg.host))throw new IllegalArgumentException("TLS certificate does not match hostname");
                endpoint=cfg.host.isEmpty()?cfg.ip:cfg.host;
                if(ending)return;
                contactsSync=new ContactAutoSync(this,cfg,identity.spki);
                if(ending){contactsSync.close();return;}
                wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"gsmgateway:running");wake.setReferenceCounted(false);wake.acquire();cpuLocked=wake.isHeld();
                if(prefs.prefs.getBoolean("wifiKeepAwake",true))try{
                    WifiManager wm=getApplicationContext().getSystemService(WifiManager.class);
                    wifiLock=wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"gsmgateway:lan");wifiLock.setReferenceCounted(false);wifiLock.acquire();wifiLocked=wifiLock.isHeld();
                }catch(Exception e){log("Wi-Fi lock unavailable");}
                if(prefs.prefs.getBoolean("rootFirewall",false)){
                    if(!prefs.prefs.edit().putBoolean("rootFirewallDirty",true).commit())throw new IOException("Firewall state storage failed");
                    firewall=new RootLanFirewall();firewall.apply(null);firewall.verify(null);firewallActive=true;securityStatus="Root firewall blocking traffic until LAN ready";
                }else{
                    if(prefs.prefs.getBoolean("rootFirewallDirty",false)){securityStatus="Previous root rules may remain; remove rules or enable root firewall";throw new IOException("Firewall cleanup required");}
                    securityStatus="LAN policy active; no system firewall";firewallActive=false;
                }
                log("Background locks: CPU="+cpuLocked+" Wi-Fi="+wifiLocked+" battery exemption="+getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()));
                log("Gateway foreground service started; audio backend="+cfg.backend+" automatic LAN="+cfg.automatic);
                if(!ending)try{reconcile();}catch(Exception e){log("Initial LAN unavailable: "+e.getClass().getSimpleName());state("Waiting for LAN / retrying");}
                main.post(()->{if(!ending)main.postDelayed(tick,4000);});
            }catch(Exception e){log("Gateway start failed: "+e.getClass().getSimpleName()+" ("+safeReason(e)+")");state("Setup incomplete");main.post(this::stopRequested);}
            finally{busy=false;}
        });return recover?START_STICKY:START_NOT_STICKY;
    }
    private static String safeReason(Exception e){String m=e.getMessage();return m!=null&&Arrays.asList("Account or ports invalid","Invalid local hostname","Automatic LAN requires a stable hostname and matching TLS certificate","Select or generate TLS identity","Enter known iPhone Wi-Fi names","Phone role and permissions required","Exynos requires J7 Core Android 11–12","TLS certificate does not match hostname").contains(m)?m:"check setup and certificate";}
    private Notification notification(String s){
        Intent open=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi=PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,GatewayService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_phone_call).setContentTitle("GSM Gateway").setContentText(s).setContentIntent(pi).setOngoing(true).setOnlyAlertOnce(true).addAction(new Notification.Action.Builder(null,"Stop gateway",stop).build()).build();
    }
    private void state(String s){status=s;main.post(()->{if(!ending&&running)getSystemService(NotificationManager.class).notify(6200,notification(s));});}
    private void log(String s){GatewayLog.add(this,s);if("SIP REGISTER acknowledged".equals(s))registered=true;else if(s.startsWith("SIP account unregistered")||s.startsWith("SIP session closed")){PalProbe p=pal;registered=p!=null&&p.hasMainRegistration();}}
    private void mainSync(Runnable r)throws Exception{
        if(Looper.myLooper()==Looper.getMainLooper()){r.run();return;}
        CountDownLatch l=new CountDownLatch(1);main.post(()->{try{r.run();}finally{l.countDown();}});if(!l.await(3,TimeUnit.SECONDS))throw new IOException("Main thread unavailable");
    }
    private void reconcile()throws Exception{
        if(ending||cfg==null||identity==null)return;
        InetAddress found;android.net.Network foundWifi;boolean foundHotspot;LanPolicy foundPolicy;
        try{
            found=LanSelector.choose(this,cfg);foundWifi=LanSelector.wifiNetwork(this,found);
            foundHotspot=LanSelector.isSoftAp(this,found);foundPolicy=LanSelector.policy(found);
        }catch(Exception e){
            releaseListeners();if(firewall!=null){firewallActive=false;try{firewall.apply(null);}catch(Exception ignored){}}
            log("LAN security: invalid interface or subnet");state("Waiting for valid private LAN");return;
        }
        final LanPolicy policy=foundPolicy;final android.net.Network wifiNetwork=foundWifi;final boolean hotspot=foundHotspot;
        final InetAddress a=policy==null?null:found;
        if(firewall!=null&&(!Objects.equals(policy,boundPolicy)||!firewallActive||android.os.SystemClock.elapsedRealtime()-firewallCheck>=30000)){
            try{if(!Objects.equals(policy,boundPolicy)||!firewallActive)firewall.apply(policy);firewall.verify(policy);firewallActive=true;firewallCheck=android.os.SystemClock.elapsedRealtime();securityStatus=policy==null?"Root firewall blocking traffic until LAN ready":"Root firewall verified for selected LAN";}
            catch(Exception e){firewallActive=false;securityStatus="Root firewall verification failed; listeners stopped";releaseListeners();try{firewall.apply(null);}catch(Exception ignored){}log("LAN security: root firewall unavailable");state("Root firewall unavailable");return;}
        }
        if(Objects.equals(policy,boundPolicy)&&Objects.equals(a,bound)&&Objects.equals(wifiNetwork,boundWifi)&&hotspot==boundHotspot&&pal!=null&&!pal.listenerFailed()){
            registered=pal.hasMainRegistration();smsConnected=pal.smsConnected();lpcConnected=pal.lpcConnected();lpcHealth=lpc==null?"LPC unavailable":lpc.healthSummary();
            if(!reachabilityReported&&android.os.SystemClock.elapsedRealtime()-boundAt>=20000){
                reachabilityReported=true;
                log("LAN reachability snapshot: PAL reached="+pal.palReached()+" SIP registered="+registered+" LPC connected="+lpcConnected+" UC ready="+smsConnected);
            }
            if(cfg.host.endsWith(".local")&&(mdns==null||!mdns.getHostName().equalsIgnoreCase(cfg.host+".")))advertise(a);
            return;
        }
        if(pal!=null||bound!=null){log("LAN address or Wi-Fi network changed; closing old listeners");releaseListeners();}
        if(a==null){address="";state("Waiting for Wi-Fi / hotspot");return;}final InetAddress selected=a;
        LpcServer nextLpc=null;PalProbe nextPal=null;
        try{
            nextLpc=new LpcServer(a,cfg.lpcPort,identity.tls,this::log);nextLpc.restrictLan(policy);
            nextPal=new PalProbe(new InetSocketAddress(a,cfg.port),identity.tls,cfg.user,cfg.password,cfg.wifi,identity.spki,nextLpc,this::log);
            boolean extended=new SettingsVault(this).prefs.getBoolean("extendedWssTimeout",false);
            nextPal.setConnectionLostTimeout(extended?90:30);log("WebSocket connection-lost timeout setting: "+(extended?90:30)+"s");
            nextPal.restrictLan(policy);PrivatePhonebook book=PhonebookVault.book(this,cfg,identity.spki);
            nextPal.configurePhonebook(book);
            PhonebookVault bookScope=new PhonebookVault(this,cfg,identity.spki);
            nextPal.observePhonebookTenant(t->{try{bookScope.rememberTenant(t);}catch(Exception e){log("Phonebook tenant save unavailable");}});
            nextPal.setAdvertisedHost(cfg.host);try{String tenant=new LpcIdentityStore(this,cfg,identity.spki).restore(nextLpc);if(tenant!=null){nextPal.restoreLpcTenant(tenant);if(bookScope.lastTenant()==null)bookScope.rememberTenant(tenant);log("LPC authorization restored for same account and TLS identity");}}catch(Exception e){log("LPC saved authorization unavailable; re-login once");}byte[] key=new SettingsVault(this).sipSecret();try{nextPal.configureGrantKey(key);}finally{Arrays.fill(key,(byte)0);}
            if(new SettingsVault(this).prefs.getBoolean("smsReceive",false)){
                nextPal.configureSms(SmsStore.get(this),new SettingsVault(this).prefs.getBoolean("smsPreview",false));
                try{avatars=new LocalAvatars(a,cfg.host,identity.tls,book,this::log,policy);nextPal.configureAvatars(avatars);log("Local avatar HTTPS listener ready");}
                catch(Exception e){log("Local avatar HTTPS unavailable; continuing without avatars");}
            }
            nextPal.configureMedia(()->new RtcLab(getApplicationContext(),this::log,cfg.source,cfg.rate).onLan(selected,hotspot).restrictLan(policy));
            if(cfg.cellular)nextPal.configureGsm(cellular,()->new RtcLab(getApplicationContext(),this::log,cfg.source,cfg.rate,true,cfg.backend!=0,cfg.backend==2).onLan(selected,hotspot).restrictLan(policy));
            log("LAN media mode="+(hotspot?"SoftAP interface":"standard")+"; configured Wi-Fi count="+cfg.wifi.split(",").length);
            if(!hotspot)try{
                WifiManager wm=getApplicationContext().getSystemService(WifiManager.class);
                String current=wm==null?"":wm.getConnectionInfo().getSSID();
                if(current!=null&&current.length()>=2&&current.startsWith("\"")&&current.endsWith("\""))current=current.substring(1,current.length()-1);
                int slot=Arrays.asList(cfg.wifi.split(",")).indexOf(current);
                log("LAN configured Wi-Fi match="+(slot>=0?Integer.toString(slot+1):"unknown/unmatched"));
            }catch(Exception e){log("LAN configured Wi-Fi match unavailable");}
            if(ending){nextLpc.close();nextPal.shutdownMedia();if(avatars!=null){avatars.close();avatars=null;}return;}
            lpc=nextLpc;pal=nextPal;bound=a;boundPolicy=policy;boundWifi=wifiNetwork;boundHotspot=hotspot;boundAt=android.os.SystemClock.elapsedRealtime();reachabilityReported=false;address=a.getHostAddress();registered=false;
            nextLpc.start();nextPal.start();final PalProbe active=nextPal;
            mainSync(()->{if(!ending&&cfg.cellular)cellular.enable(active);});
            if(cfg.host.endsWith(".local"))advertise(a);else state("Listening on local network");
            log("Gateway listeners bound to current LAN");

        }catch(Exception e){if(nextLpc!=null)nextLpc.close();if(nextPal!=null){nextPal.shutdownMedia();try{nextPal.stop(500);}catch(Exception ignored){}}releaseListeners();throw e;}
    }
    private void advertise(InetAddress a){
        releaseMdns();
        try{
            WifiManager wifi=getApplicationContext().getSystemService(WifiManager.class);
            if(wifi!=null){multicast=wifi.createMulticastLock("gsmgateway-mdns");multicast.setReferenceCounted(false);multicast.acquire();}
            String label=cfg.host.substring(0,cfg.host.length()-6);
            mdns=JmDNS.create(a,label);
            mdns.registerService(ServiceInfoCreate(label,cfg.port));
            if(!mdns.getHostName().equalsIgnoreCase(cfg.host+"."))throw new IOException("mDNS hostname conflict");
            log("Stable local DNS advertised");state("Listening on local network");
        }catch(Exception e){releaseMdns();log("mDNS advertisement unavailable: "+e.getClass().getSimpleName());state("LAN active; local DNS not verified");}
    }
    private void releaseMdns(){
        if(mdns!=null){try{mdns.close();}catch(Exception ignored){}mdns=null;}
        if(multicast!=null){try{multicast.release();}catch(Exception ignored){}multicast=null;}
    }
    private static javax.jmdns.ServiceInfo ServiceInfoCreate(String label,int port){return javax.jmdns.ServiceInfo.create("_gsmgateway._tcp.local.",label,port,"GSM Gateway");}
    private void releaseListeners(){
        try{mainSync(()->cellular.disable());}catch(Exception ignored){}
        PalProbe old=pal;LpcServer lp=lpc;pal=null;lpc=null;bound=null;boundPolicy=null;boundWifi=null;boundHotspot=false;address="";registered=false;smsConnected=false;lpcConnected=false;lpcHealth="LPC stopped";
        if(old!=null){try{old.shutdownMedia();}catch(Exception ignored){}try{old.stop(1000);}catch(Exception ignored){}}
        if(lp!=null)lp.close();
        if(avatars!=null){avatars.close();avatars=null;}
        releaseMdns();
    }
    private void releasePower(){
        if(wake!=null&&wake.isHeld())wake.release();cpuLocked=false;
        if(wifiLock!=null&&wifiLock.isHeld())wifiLock.release();wifiLocked=false;
    }
    private void stopRequested(){
        new SettingsVault(this).prefs.edit().putBoolean("gatewayWanted",false).commit();
        if(ending)return;ending=true;stopping=true;status="Stopping";main.removeCallbacks(tick);if(contactsSync!=null)contactsSync.close();
        io.execute(()->{releaseListeners();releasePower();if(firewall!=null){try{firewall.remove();new SettingsVault(this).prefs.edit().putBoolean("rootFirewallDirty",false).commit();securityStatus="Root firewall removed on stop";}catch(Exception e){securityStatus="Root firewall cleanup failed; use Remove firewall rules";log("Root firewall cleanup failed");}firewallActive=false;}main.post(()->{running=false;stopping=false;status="Stopped";endpoint="";stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();});});
    }
    @Override public void onDestroy(){main.removeCallbacks(tick);if(contactsSync!=null)contactsSync.close();if(!ending){ending=true;stopping=true;io.execute(()->{releaseListeners();releasePower();firewallActive=false;running=false;stopping=false;status="Stopped";endpoint="";});}if(current==this)current=null;io.shutdown();super.onDestroy();}
    static void phonebookChanged(){GatewayService s=current;if(s==null||s.ending)return;try{s.io.execute(()->{PalProbe p=s.pal;if(p!=null&&!s.ending)p.refreshPhonebookNames();});}catch(RejectedExecutionException ignored){}}
    static void smsDirectoryChanged(String peer){GatewayService s=current;if(s==null||s.ending)return;try{s.io.execute(()->{PalProbe p=s.pal;if(p!=null)p.smsDirectoryChanged(peer);});}catch(java.util.concurrent.RejectedExecutionException ignored){}}
    static void publishSms(SmsChat.Message m,boolean push){GatewayService s=current;if(s==null||s.ending)return;try{s.io.execute(()->{PalProbe p=s.pal;if(p!=null&&!s.ending)try{p.publishSms(m,push);}catch(Exception e){s.log("SMS live publication failed");}});}catch(java.util.concurrent.RejectedExecutionException ignored){}}
    static void audioAction(int action){GatewayService s=current;if(s==null||s.ending)return;s.io.execute(()->{PalProbe p=s.pal;if(p==null)return;try{boolean ok=action==0?p.answerAudio():action==1?p.dialAudio():p.hangupAudio();if(!ok)s.log("No eligible lab call");}catch(Exception e){s.log("Lab call action failed");}});}
    static void testPush(boolean call){GatewayService s=current;if(s==null||s.ending)return;s.io.execute(()->{PalProbe p=s.pal;if(p==null)return;try{if(!p.sendTest(call))s.log("No authorized LPC device or pending test");}catch(Exception e){s.log("Push test failed");}});}
}
