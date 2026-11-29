package org.persisca.gsmgateway;
import android.content.Context;
import android.os.Build;
import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import io.github.muntashirakon.adb.AdbStream;
import io.github.muntashirakon.adb.android.AdbMdns;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.*;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.math.BigInteger;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/** Local TLS ADB only. Adapted from Tether Adb.kt, MIT. Never accepts remote host or arbitrary commands from UI. */
final class LocalAdb extends AbsAdbConnectionManager {
    private static LocalAdb instance;
    private final Context context;
    private final PrivateKey key;
    private final java.security.cert.Certificate cert;
    private LocalAdb(Context c)throws Exception{
        context=c.getApplicationContext();setApi(Build.VERSION.SDK_INT);setTimeout(10,TimeUnit.SECONDS);
        File file=new File(context.getFilesDir(),"local-adb-identity.bin");
        android.util.AtomicFile af=new android.util.AtomicFile(file);
        if(!file.exists()){
            KeyPairGenerator gen=KeyPairGenerator.getInstance("RSA");gen.initialize(2048);KeyPair kp=gen.generateKeyPair();
            X500Name name=new X500Name("CN=Android GSM Gateway");long now=System.currentTimeMillis();
            JcaX509v3CertificateBuilder b=new JcaX509v3CertificateBuilder(name,new BigInteger(120,new SecureRandom()).add(BigInteger.ONE),new Date(now-86400000L),new Date(now+20L*365*86400000),name,kp.getPublic());
            java.security.cert.Certificate x=new JcaX509CertificateConverter().setProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider()).getCertificate(b.build(new JcaContentSignerBuilder("SHA256withRSA").build(kp.getPrivate())));
            FileOutputStream out=af.startWrite();try{DataOutputStream d=new DataOutputStream(out);byte[] k=kp.getPrivate().getEncoded(),v=x.getEncoded();d.writeInt(k.length);d.write(k);d.writeInt(v.length);d.write(v);d.flush();af.finishWrite(out);}catch(Exception e){af.failWrite(out);throw e;}
        }
        try(DataInputStream d=new DataInputStream(af.openRead())){
            byte[] k=readBlob(d),v=readBlob(d);key=KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(k));Arrays.fill(k,(byte)0);cert=CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(v));
        }
    }
    private static byte[] readBlob(DataInputStream d)throws IOException{int n=d.readInt();if(n<1||n>16384)throw new IOException("identity format");byte[] b=new byte[n];d.readFully(b);return b;}
    static synchronized LocalAdb get(Context c)throws Exception{if(instance==null)instance=new LocalAdb(c);return instance;}
    @Override protected PrivateKey getPrivateKey(){return key;}
    @Override protected java.security.cert.Certificate getCertificate(){return cert;}
    @Override protected String getDeviceName(){return "gsm-gateway";}
    private static boolean local(InetAddress addr){try{return addr.isLoopbackAddress()||NetworkInterface.getByInetAddress(addr)!=null;}catch(Exception e){return false;}}
    private InetSocketAddress discover(String type)throws Exception{
        AtomicReference<InetSocketAddress> found=new AtomicReference<>();CountDownLatch latch=new CountDownLatch(1);
        AdbMdns mdns=new AdbMdns(context,type,(a,p)->{if(a!=null&&p>0&&p<=65535&&local(a)){found.compareAndSet(null,new InetSocketAddress(a,p));latch.countDown();}});
        mdns.start();try{latch.await(12,TimeUnit.SECONDS);}finally{mdns.stop();}
        if(found.get()==null)throw new IOException("Local wireless debugging service not found");return found.get();
    }
    synchronized boolean pairLocal(String code)throws Exception{InetSocketAddress a=discover(AdbMdns.SERVICE_TYPE_TLS_PAIRING);return pair(a.getAddress().getHostAddress(),a.getPort(),code);}
    synchronized boolean connectLocal()throws Exception{
        if(isConnected())return true;InetSocketAddress a=discover(AdbMdns.SERVICE_TYPE_TLS_CONNECT);return connect(a.getAddress().getHostAddress(),a.getPort());
    }
    synchronized AdbStream openPcm(String apk)throws Exception{
        if(!connectLocal())throw new IOException("ADB TLS unavailable");
        String cmd="PATH=/system/bin:/system/xbin; export PATH; test \"$(id -u)\" = 2000 || exit 1; CLASSPATH="+RootProbeRunner.quote(apk)+" exec /system/bin/app_process / org.persisca.gsmgateway.RootPcmWorker shell";
        return openStream("shell,v2,raw:"+cmd);
    }
    synchronized boolean checkShell()throws Exception{
        if(!connectLocal())return false;
        try(AdbStream s=openStream("shell,raw:id -u")){byte[] b=new byte[32];InputStream in=s.openInputStream();ByteArrayOutputStream o=new ByteArrayOutputStream();int n;while((n=in.read(b))>0){o.write(b,0,n);if(o.size()>32)return false;}return "2000".equals(o.toString("UTF-8").trim());}
    }
    static synchronized void disconnectLocal(){LocalAdb old=instance;instance=null;if(old!=null)new Thread(()->{try{old.close();}catch(Exception ignored){}},"adb-close").start();}
}
