package org.persisca.gsmgateway;

import android.content.Context;
import android.media.AudioFormat;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import org.webrtc.audio.ExternalPcmSink;
import org.webrtc.audio.JavaAudioDeviceModule;

/** Bounded, per-call PCM transport. No socket, file, microphone or speaker fallback. */
final class RootPcmBridge implements ExternalPcmSink {
    private final String apk;private final Context context;private final boolean shell;private volatile AdbPcmStream adbStream;private volatile boolean startupFinished;
    private final Consumer<String> log;
    private final ArrayBlockingQueue<byte[]> down=new ArrayBlockingQueue<>(8),up=new ArrayBlockingQueue<>(8);
    private final byte[] silence=new byte[PcmFrames.BYTES];
    private final AtomicLong rxFrames=new AtomicLong(),txFrames=new AtomicLong(),missing=new AtomicLong(),drops=new AtomicLong();
    private volatile Process process;
    private volatile boolean closed,started,ready;
    private volatile int rxRate,txRate;
    private long nextCapture;
    RootPcmBridge(Context c,Consumer<String> logger,boolean shell){context=c.getApplicationContext();apk=c.getApplicationInfo().sourceDir;log=logger;this.shell=shell;}
    synchronized void start(){
        if(closed||started)return;started=true;
        Thread t=new Thread(this::run,"gsm-root-pcm");t.setDaemon(true);t.start();
    }
    private void run(){
        if(shell){runShell();return;}
        Process p=null;
        try{
            String cmd="PATH=/system/bin:/system/xbin; export PATH; test \"$(id -u)\" = 0 || exit 1; CLASSPATH="+RootProbeRunner.quote(apk)+" exec /system/bin/app_process / org.persisca.gsmgateway.RootPcmWorker";
            p=new ProcessBuilder("su","-c",cmd).start();process=p;
            if(closed){p.destroy();return;}
            final Process child=p;
            Thread err=new Thread(()->{try(BufferedReader br=new BufferedReader(new InputStreamReader(child.getErrorStream(),java.nio.charset.StandardCharsets.UTF_8))){String s;while((s=br.readLine())!=null)if(s.startsWith("GSM-PCM "))log.accept("Root PCM: "+DiagnosticJournal.safeLine(s.substring(8)));}catch(IOException ignored){}},"gsm-root-logs");err.setDaemon(true);err.start();
            Thread timeout=new Thread(()->{try{Thread.sleep(15000);}catch(InterruptedException ignored){}if(!startupFinished&&!closed){log.accept("Root PCM startup timed out");terminate(child);}},"gsm-root-start-timeout");timeout.setDaemon(true);timeout.start();
            DataInputStream input=new DataInputStream(new BufferedInputStream(p.getInputStream()));
            if(input.readInt()!=0x4750434d||input.readInt()!=1)throw new IOException("PCM header");
            int rr=input.readInt(),tr=input.readInt();
            if(!validRate(rr)||!validRate(tr))throw new IOException("PCM rate");
            rxRate=rr;txRate=tr;ready=true;startupFinished=true;
            log.accept("Root PCM negotiated RX="+rr+" TX="+tr+" (0 = unavailable), bridge 48000 mono");
            if(rr==0&&tr==0)return;
            Thread writer=new Thread(()->writeLoop(child),"gsm-root-pcm-write");writer.setDaemon(true);writer.start();
            if(rr==0){while(!closed&&child.isAlive())Thread.sleep(100);}
            else while(!closed){byte[] frame=new byte[PcmFrames.BYTES];input.readFully(frame);offer(down,frame);}
        }catch(Exception e){if(!closed)log.accept("Root PCM ended: "+e.getClass().getSimpleName());}
        finally{startupFinished=true;ready=false;rxRate=txRate=0;if(p!=null)terminate(p);process=null;down.clear();up.clear();}
    }
    private void runShell(){
        AdbPcmStream s=null;
        try{
            s=new AdbPcmStream(LocalAdb.get(context).openPcm(apk),log);adbStream=s;if(closed)return;
            final AdbPcmStream child=s;
            Thread timeout=new Thread(()->{try{Thread.sleep(15000);}catch(InterruptedException ignored){}if(!startupFinished&&!closed){log.accept("Shell PCM startup timed out");try{child.close();}catch(Exception ignored){}}},"adb-pcm-timeout");timeout.setDaemon(true);timeout.start();
            DataInputStream input=new DataInputStream(new BufferedInputStream(s.input()));
            if(input.readInt()!=0x4750434d||input.readInt()!=1)throw new IOException("PCM header");
            int rr=input.readInt(),tr=input.readInt();if(!validRate(rr)||!validRate(tr))throw new IOException("PCM rate");
            rxRate=rr;txRate=tr;startupFinished=true;ready=true;log.accept("Shell PCM negotiated RX="+rr+" TX="+tr+" (0 = unavailable)");
            if(rr==0&&tr==0)return;
            Thread writer=new Thread(()->{try{OutputStream out=child.output();while(!closed&&ready){byte[] f=up.poll(100,TimeUnit.MILLISECONDS);if(f!=null&&txRate>0){out.write(f);txFrames.incrementAndGet();}}}catch(Exception e){if(!closed)log.accept("Shell PCM writer ended: "+e.getClass().getSimpleName());}},"adb-pcm-write");writer.setDaemon(true);writer.start();
            while(!closed){if(rr==0){if(input.read()<0)break;}else{byte[] f=new byte[PcmFrames.BYTES];input.readFully(f);offer(down,f);}}
        }catch(Exception e){if(!closed)log.accept("Shell PCM ended: "+e.getClass().getSimpleName());}
        finally{startupFinished=true;ready=false;rxRate=txRate=0;if(s!=null)try{s.close();}catch(Exception ignored){}adbStream=null;down.clear();up.clear();}
    }
    private static boolean validRate(int r){return r==0||r==48000||r==44100||r==32000||r==16000||r==8000;}
    private void writeLoop(Process p){
        try(OutputStream out=new BufferedOutputStream(p.getOutputStream())){
            while(!closed&&ready&&p.isAlive()){
                byte[] frame=up.poll(100,TimeUnit.MILLISECONDS);
                if(frame!=null&&txRate>0){out.write(frame);out.flush();txFrames.incrementAndGet();}
            }
        }catch(Exception e){if(!closed)log.accept("Root PCM writer ended: "+e.getClass().getSimpleName());}
    }
    private void offer(ArrayBlockingQueue<byte[]> q,byte[] frame){if(!q.offer(frame)){q.poll();if(!q.offer(frame))return;drops.incrementAndGet();}}
    long capture(ByteBuffer buffer,int format,int channels,int rate,int ignored,long timestamp){
        // The SDK's external record path is not paced by AudioRecord; explicitly clock 10ms.
        long now=System.nanoTime();if(nextCapture==0||nextCapture<now-10000000L)nextCapture=now;
        while(!closed&&!Thread.currentThread().isInterrupted()&&nextCapture>(now=System.nanoTime()))LockSupport.parkNanos(nextCapture-now);
        nextCapture+=10000000L;
        byte[] frame=ready&&rxRate>0&&!closed?down.poll():null;
        if(frame!=null)rxFrames.incrementAndGet();else{frame=silence;missing.incrementAndGet();}
        buffer.clear();
        if(format==AudioFormat.ENCODING_PCM_16BIT&&channels==1&&rate==48000&&buffer.capacity()==PcmFrames.BYTES)buffer.put(frame);
        else while(buffer.hasRemaining())buffer.put((byte)0);
        buffer.rewind();return 0;
    }
    @Override public void onWebRtcAudioTrackSamplesReady(JavaAudioDeviceModule.AudioSamples samples){
        if(closed||!ready||txRate==0)return;
        byte[] b=samples.getData();
        if(samples.getAudioFormat()==AudioFormat.ENCODING_PCM_16BIT&&samples.getChannelCount()==1&&samples.getSampleRate()==48000&&b.length==PcmFrames.BYTES)offer(up,b);
    }
    String stats(){return (shell?"Shell":"Root")+" PCM frames from modem +"+rxFrames.getAndSet(0)+" to helper +"+txFrames.getAndSet(0)+" missing +"+missing.getAndSet(0)+" queue drops +"+drops.getAndSet(0)+" native RX="+rxRate+" TX="+txRate;}
    private static void terminate(Process p){try{p.getOutputStream().close();}catch(Exception ignored){}try{if(!p.waitFor(300,TimeUnit.MILLISECONDS))p.destroy();}catch(Exception ignored){}if(p.isAlive())p.destroyForcibly();}
    void close(){closed=true;ready=false;down.clear();up.clear();AdbPcmStream a=adbStream;if(a!=null){Thread t=new Thread(()->{try{a.close();}catch(Exception ignored){}},"adb-pcm-close");t.setDaemon(true);t.start();}Process p=process;if(p!=null){Thread t=new Thread(()->terminate(p),"gsm-root-close");t.setDaemon(true);t.start();}}
}
