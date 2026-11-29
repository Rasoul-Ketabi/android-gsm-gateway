package org.persisca.gsmgateway;

import android.content.Context;
import android.media.*;
import android.os.SystemClock;
import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** Dedicated Magisk child. Its only PCM I/O is the inherited private stdin/stdout pipes. */
public final class RootPcmWorker {
    private static final int MAGIC=0x4750434d, VERSION=1;
    private static final int[] RATES={48000,44100,32000,16000,8000};
    private static void log(String s){System.err.println("GSM-PCM "+s);}
    private static AudioDeviceInfo device(AudioManager m,boolean output){
        for(AudioDeviceInfo d:m.getDevices(output?AudioManager.GET_DEVICES_OUTPUTS:AudioManager.GET_DEVICES_INPUTS))
            if(d.getType()==AudioDeviceInfo.TYPE_TELEPHONY)return d;
        return null;
    }
    private static boolean active(AudioManager m){return m.getMode()==AudioManager.MODE_IN_CALL;}
    private static int type(AudioDeviceInfo d){return d==null?-1:d.getType();}
    private static AudioRecord record(Context ctx,AudioManager m){
        AudioDeviceInfo rx=device(m,false);
        // Prefer isolated downlink; do not capture the physical microphone as a fallback.
        for(int path=0;path<3;path++)for(int rate:RATES){
            if(!active(m))return null;
            if(path==1&&rx==null)continue;
            int source=path==0?MediaRecorder.AudioSource.VOICE_DOWNLINK:path==1?MediaRecorder.AudioSource.DEFAULT:MediaRecorder.AudioSource.VOICE_CALL;
            AudioRecord r=null;boolean keep=false;
            try{
                int min=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
                if(min<=0)continue;
                AudioRecord.Builder b=new AudioRecord.Builder().setAudioSource(source)
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                    .setBufferSizeInBytes(Math.max(min,rate*2/25));
                if(android.os.Build.VERSION.SDK_INT>=31)b.setContext(ctx);
                r=b.build();if(r.getState()!=AudioRecord.STATE_INITIALIZED){log("RX source="+source+" rate="+rate+" not initialized");continue;}
                if(path==1&&!r.setPreferredDevice(rx))continue;
                r.startRecording();if(r.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)continue;
                short[] test=new short[rate/100];int count=0;long deadline=SystemClock.elapsedRealtime()+250;
                while(count<test.length&&SystemClock.elapsedRealtime()<deadline&&active(m)){
                    int n=r.read(test,count,test.length-count,AudioRecord.READ_NON_BLOCKING);
                    if(n<0)break;if(n==0)SystemClock.sleep(5);else count+=n;
                }
                if(count!=test.length||(path==1&&type(r.getRoutedDevice())!=AudioDeviceInfo.TYPE_TELEPHONY))continue;
                keep=true;log("RX opened source="+source+" rate="+rate+" route="+type(r.getRoutedDevice())+(path==2?" mixed VOICE_CALL, possible echo":""));return r;
            }catch(Exception e){log("RX source="+source+" rate="+rate+" "+e.getClass().getSimpleName()+": "+(e.getMessage()==null?"":e.getMessage().replaceAll("[\\r\\n]"," ").substring(0,Math.min(120,e.getMessage().length()))));}
            finally{if(!keep)release(r);}
        }
        log("RX unavailable");return null;
    }
    private static AudioTrack output(AudioManager m){
        AudioDeviceInfo tx=device(m,true);if(tx==null){log("TX unavailable: no declared telephony output");return null;}
        for(int rate:RATES){
            if(!active(m))return null;
            AudioTrack t=null;boolean keep=false;
            try{
                int min=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);if(min<=0)continue;
                t=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(Math.max(min,rate*2/25)).build();
                if(t.getState()!=AudioTrack.STATE_INITIALIZED||!t.setPreferredDevice(tx))continue;
                t.play();short[] silence=new short[rate/100];long deadline=SystemClock.elapsedRealtime()+350;
                while(SystemClock.elapsedRealtime()<deadline&&active(m)){
                    int route=type(t.getRoutedDevice());if(route>=0&&route!=AudioDeviceInfo.TYPE_TELEPHONY)break;
                    t.write(silence,0,silence.length,AudioTrack.WRITE_NON_BLOCKING);
                    if(route==AudioDeviceInfo.TYPE_TELEPHONY&&t.getPlaybackHeadPosition()>0){keep=true;log("TX opened rate="+rate+" route=18");return t;}
                    SystemClock.sleep(10);
                }
                log("TX rate="+rate+" route not verified");
            }catch(Exception e){log("TX rate="+rate+" "+e.getClass().getSimpleName());}
            finally{if(!keep)release(t);}
        }
        log("TX unavailable");return null;
    }
    private static void release(AudioRecord r){if(r!=null){try{r.stop();}catch(Exception ignored){}try{r.release();}catch(Exception ignored){}}}
    private static void release(AudioTrack t){if(t!=null){try{t.stop();}catch(Exception ignored){}try{t.release();}catch(Exception ignored){}}}
    public static void main(String[] args){
        int uid=android.os.Process.myUid();boolean shell=args.length==1&&"shell".equals(args[0]);if(uid!=(shell?2000:0)){log("Expected privileged UID required");return;}
        log("actual UID="+uid);
        AtomicBoolean running=new AtomicBoolean(true);
        AtomicLong injected=new AtomicLong(),injectPeak=new AtomicLong();
        AudioRecord rec=null;AudioTrack out=null;Thread uplink=null;
        try{
            Context ctx=PrivilegedAudioProbe.initialize(RootPcmWorker::log);
            AudioManager m=PrivilegedAudioProbe.manager(ctx);
            if(!active(m)){log("Not in active cellular audio mode; no PCM opened");return;}
            rec=record(ctx,m);out=output(m);
            if(!active(m)){log("Call ended during setup");return;}
            DataOutputStream pcm=new DataOutputStream(new BufferedOutputStream(System.out));
            int rr=rec==null?0:rec.getSampleRate(),tr=out==null?0:out.getSampleRate();
            pcm.writeInt(MAGIC);pcm.writeInt(VERSION);pcm.writeInt(rr);pcm.writeInt(tr);pcm.flush();
            if(rec==null&&out==null){log("No usable cellular audio route");return;}
            final AudioTrack tx=out;
            uplink=new Thread(()->{
                byte[] bytes=new byte[PcmFrames.BYTES];short[] full=new short[PcmFrames.SAMPLES],nativeFrame=new short[tr==0?480:tr/100];
                try(DataInputStream input=new DataInputStream(new BufferedInputStream(System.in))){
                    while(running.get()){
                        input.readFully(bytes);
                        if(tx==null||!active(m))continue;
                        // Never send audible samples to a physical speaker or unknown route.
                        if(type(tx.getRoutedDevice())!=AudioDeviceInfo.TYPE_TELEPHONY){log("TX route lost; stopping bridge");break;}
                        PcmFrames.decode(bytes,full);PcmFrames.convert(full,nativeFrame);
                        int n=tx.write(nativeFrame,0,nativeFrame.length,AudioTrack.WRITE_NON_BLOCKING);
                        if(n<0){log("TX write error="+n);break;}
                        injected.addAndGet(n);injectPeak.accumulateAndGet(PcmFrames.peak(nativeFrame),Math::max);
                    }
                }catch(IOException ignored){}
                finally{running.set(false);}
            },"gsm-root-uplink");uplink.setDaemon(true);uplink.start();
            byte[] bytes=new byte[PcmFrames.BYTES];short[] full=new short[PcmFrames.SAMPLES],nativeFrame=new short[rr==0?480:rr/100];
            long count=0,peak=0,last=SystemClock.elapsedRealtime();int offset=0;
            while(running.get()&&active(m)){
                if(rec!=null){
                    int n=rec.read(nativeFrame,offset,nativeFrame.length-offset,AudioRecord.READ_NON_BLOCKING);
                    if(n<0){log("RX read error="+n);break;}
                    if(n==0)SystemClock.sleep(3);else offset+=n;
                    if(offset==nativeFrame.length){
                        count+=offset;peak=Math.max(peak,PcmFrames.peak(nativeFrame));offset=0;
                        PcmFrames.convert(nativeFrame,full);PcmFrames.encode(full,bytes);pcm.write(bytes);pcm.flush();
                    }
                }else SystemClock.sleep(10);
                long now=SystemClock.elapsedRealtime();if(now-last>=5000){log("RX samples="+count+" peak="+peak+" TX written="+injected.getAndSet(0)+" peak="+injectPeak.getAndSet(0));count=peak=0;last=now;}
            }
        }catch(Exception e){log("Worker error "+e.getClass().getSimpleName());}
        finally{running.set(false);release(rec);release(out);log("Worker stopped");}
        // All streams are tied to the child. No persistent privileged listener.
        System.exit(0);
    }
}
