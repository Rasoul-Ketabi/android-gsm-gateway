package org.persisca.gsmgateway;

import android.content.Context;
import android.media.AudioManager;
import android.os.Build;
import android.os.SystemClock;
import java.io.*;
import java.util.concurrent.atomic.*;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/** Explicit device-specific backend from the Tether b011c75 live AP bridge.
 * No modem PCM takeover. Both directions share a reversible native transaction. */
public final class ExynosPcmWorker {
    private static native String nativeStart(int rate);
    private static native int nativeRead(short[] out);
    private static native int nativeWrite(short[] in,int count);
    private static native boolean nativeRouteIntact();
    private static native void nativeClose();
    private static final ReentrantReadWriteLock lock=new ReentrantReadWriteLock();
    private static final AtomicBoolean running=new AtomicBoolean(true);
    private static boolean opened;
    private static void log(String s){System.err.println("GSM-PCM "+s);}
    private static void closeNative(){
        running.set(false);lock.writeLock().lock();
        try{if(opened){nativeClose();opened=false;log("Exynos native transaction closed; mixer restoration attempted");}}
        finally{lock.writeLock().unlock();}
    }
    private static void load()throws Exception{
        File apk=new File(System.getProperty("java.class.path","")).getCanonicalFile();
        if(!apk.getPath().startsWith("/data/app/")||!apk.getName().equals("base.apk"))throw new IOException("unexpected APK location");
        String arch=android.os.Process.is64Bit()?"arm64":"arm";
        String abi=android.os.Process.is64Bit()?"arm64-v8a":"armeabi-v7a";
        File lib=new File(apk.getParentFile(),"lib/"+arch+"/libgateway_exynos.so").getCanonicalFile();
        if(lib.isFile()&&lib.getPath().startsWith(apk.getParent()+"/lib/"+arch+"/"))System.load(lib.getPath());
        else System.load(apk.getPath()+"!/lib/"+abi+"/libgateway_exynos.so");
    }
    private static boolean allowed(){return android.os.Process.myUid()==0&&Build.DEVICE.equalsIgnoreCase("j7velte")&&Build.VERSION.SDK_INT>=30&&Build.VERSION.SDK_INT<=32;}
    public static void main(String[] args){
        Thread up=null;AtomicLong written=new AtomicLong(),upPeak=new AtomicLong();AtomicBoolean eof=new AtomicBoolean(false);
        try{
            if(!allowed()){log("Exynos denied: requires j7velte, Android 11–12 and UID 0");return;}
            log("Exynos actual UID=0 device="+Build.DEVICE+" SDK="+Build.VERSION.SDK_INT);
            Runtime.getRuntime().addShutdownHook(new Thread(ExynosPcmWorker::closeNative,"exynos-restore"));
            // Monitor the inherited control/PCM pipe from the start, including native setup.
            final java.util.concurrent.ArrayBlockingQueue<byte[]> uplink=new java.util.concurrent.ArrayBlockingQueue<>(8);
            Thread stdin=new Thread(()->{
                try(DataInputStream d=new DataInputStream(new BufferedInputStream(System.in))){
                    while(running.get()){byte[] b=new byte[PcmFrames.BYTES];d.readFully(b);if(!uplink.offer(b)){uplink.poll();uplink.offer(b);}}
                }catch(IOException ignored){}
                finally{eof.set(true);running.set(false);}
            },"exynos-stdin");stdin.setDaemon(true);stdin.start();
            Context ctx=PrivilegedAudioProbe.initialize(ExynosPcmWorker::log);AudioManager m=PrivilegedAudioProbe.manager(ctx);
            long deadline=SystemClock.elapsedRealtime()+3500;
            while(running.get()&&m.getMode()!=AudioManager.MODE_IN_CALL&&SystemClock.elapsedRealtime()<deadline)SystemClock.sleep(30);
            if(!running.get()||m.getMode()!=AudioManager.MODE_IN_CALL){log("Exynos requires active cellular audio mode");return;}
            load();
            lock.writeLock().lock();
            try{
                if(!running.get())return;
                String error=nativeStart(48000);
                if(error!=null){log("Exynos setup refused: "+error);return;}
                opened=true;
            }finally{lock.writeLock().unlock();}
            if(!running.get())return;
            log("Exynos AP native open: 48000 stereo hardware / 48000 mono bridge; verify voice both ways");
            DataOutputStream pcm=new DataOutputStream(new BufferedOutputStream(System.out));
            pcm.writeInt(0x4750434d);pcm.writeInt(1);pcm.writeInt(48000);pcm.writeInt(48000);pcm.flush();
            up=new Thread(()->{
                short[] samples=new short[480];
                try{
                    while(running.get()){
                        byte[] b=uplink.poll(100,java.util.concurrent.TimeUnit.MILLISECONDS);
                        if(b==null)continue;PcmFrames.decode(b,samples);
                        lock.readLock().lock();
                        try{
                            if(!running.get()||!opened)break;
                            if(!nativeRouteIntact()){log("Exynos mixer changed; stop");break;}
                            int n=nativeWrite(samples,samples.length);
                            if(n!=samples.length){log("Exynos native TX error="+n);break;}
                            written.addAndGet(n);upPeak.accumulateAndGet(PcmFrames.peak(samples),Math::max);
                        }finally{lock.readLock().unlock();}
                    }
                }catch(Exception e){log("Exynos TX stopped: "+e.getClass().getSimpleName());}
                finally{running.set(false);}
            },"exynos-tx");up.setDaemon(true);up.start();
            short[] samples=new short[480];byte[] frame=new byte[960];
            long count=0,peak=0,last=SystemClock.elapsedRealtime(),lastRoute=last;
            while(running.get()&&!eof.get()){
                if(m.getMode()!=AudioManager.MODE_IN_CALL){log("Exynos call mode ended");break;}
                int n;
                lock.readLock().lock();
                try{
                    if(!running.get()||!opened)break;
                    long now=SystemClock.elapsedRealtime();
                    if(now-lastRoute>=250){if(!nativeRouteIntact()){log("Exynos mixer changed; stop");break;}lastRoute=now;}
                    n=nativeRead(samples);
                }finally{lock.readLock().unlock();}
                if(n!=samples.length){log("Exynos native RX error="+n);break;}
                count+=n;peak=Math.max(peak,PcmFrames.peak(samples));
                PcmFrames.encode(samples,frame);pcm.write(frame);pcm.flush();
                long now=SystemClock.elapsedRealtime();if(now-last>=5000){log("Exynos RX samples="+count+" peak="+peak+" TX written="+written.getAndSet(0)+" peak="+upPeak.getAndSet(0));count=peak=0;last=now;}
            }
        }catch(Throwable e){log("Exynos worker failed: "+e.getClass().getSimpleName());}
        finally{closeNative();}
    }
}
