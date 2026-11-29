package org.persisca.gsmgateway;

import android.content.Context;
import android.media.*;
import android.os.SystemClock;
import java.util.function.Consumer;

/** Tether-style Android 11+ route probe. Never alters call volume, mode, mic mute or policy. */
final class CellularRouteProbe {
    private static final int[] RATES={48000,44100,32000,16000,8000};
    private static AudioDeviceInfo telephony(AudioManager m,boolean output){
        for(AudioDeviceInfo d:m.getDevices(output?AudioManager.GET_DEVICES_OUTPUTS:AudioManager.GET_DEVICES_INPUTS))
            if(d.getType()==AudioDeviceInfo.TYPE_TELEPHONY)return d;
        return null;
    }
    private static int type(AudioDeviceInfo d){return d==null?-1:d.getType();}
    private static boolean active(AudioManager m){return m.getMode()==AudioManager.MODE_IN_CALL;}
    static void run(Context context,AudioManager m,Consumer<String> log){
        AudioDeviceInfo rx=telephony(m,false),tx=telephony(m,true);
        log.accept("Telephony input declared="+(rx!=null)+" output declared="+(tx!=null));
        boolean signal=false,readable=false;
        for(int rate:RATES){
            if(!active(m))break;
            for(int path=0;path<3;path++){
                if(!active(m))break;
                if(path==2&&rx==null)continue;
                int source=path==0?MediaRecorder.AudioSource.VOICE_DOWNLINK:path==1?MediaRecorder.AudioSource.VOICE_CALL:MediaRecorder.AudioSource.DEFAULT;
                int result=capture(context,m,source,rate,path==2?rx:null,log);
                if(result>0)readable=true;
                if(result==2){signal=true;break;}
            }
            if(signal)break;
        }
        log.accept("Cellular capture summary: readable="+readable+" nonzero="+signal+"; mixed VOICE_CALL is not isolated downlink");
        if(tx==null){log.accept("Telephony TX not declared; no output opened");return;}
        boolean routed=false;
        for(int rate:RATES){if(!active(m))break;if(injectSilence(m,tx,rate,log)){routed=true;break;}}
        log.accept("Cellular TX route verified="+routed+"; silence only, actual speech injection not verified");
    }
    private static int capture(Context ctx,AudioManager m,int source,int rate,AudioDeviceInfo dev,Consumer<String> log){
        String label="Cellular RX "+(dev==null?"source="+source:"preferred TELEPHONY_RX")+" rate="+rate;
        AudioRecord rec=null;
        try{
            int min=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(min<=0){log.accept(label+" unsupported minBuffer="+min);return 0;}
            AudioRecord.Builder b=new AudioRecord.Builder().setAudioSource(source)
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                .setBufferSizeInBytes(Math.max(min,rate*2/25));
            if(android.os.Build.VERSION.SDK_INT>=31)b.setContext(ctx);
            rec=b.build();
            if(rec.getState()!=AudioRecord.STATE_INITIALIZED){log.accept(label+" not initialized");return 0;}
            if(dev!=null&&!rec.setPreferredDevice(dev)){log.accept(label+" preferred device refused");return 0;}
            if(!active(m))return 0;
            rec.startRecording();
            if(rec.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING){log.accept(label+" not recording");return 0;}
            short[] samples=new short[rate/50];int count=0,peak=0;long until=SystemClock.elapsedRealtime()+400;
            while(SystemClock.elapsedRealtime()<until&&active(m)){
                int n=rec.read(samples,0,samples.length,AudioRecord.READ_NON_BLOCKING);
                if(n<0){log.accept(label+" read error="+n);return 0;}
                for(int i=0;i<n;i++)peak=Math.max(peak,Math.abs((int)samples[i]));
                count+=n;if(n==0)SystemClock.sleep(10);
            }
            int route=type(rec.getRoutedDevice());
            log.accept(label+" routedType="+route+" samples="+count+" peak="+peak);
            if(dev!=null&&route!=AudioDeviceInfo.TYPE_TELEPHONY)return 0;
            return count>=rate/50?(peak>0?2:1):0;
        }catch(Exception e){log.accept(label+" "+e.getClass().getSimpleName());return 0;}
        finally{if(rec!=null){try{rec.stop();}catch(Exception ignored){}try{rec.release();}catch(Exception ignored){}}}
    }
    private static boolean injectSilence(AudioManager m,AudioDeviceInfo device,int rate,Consumer<String> log){
        AudioTrack track=null;String label="Cellular TX rate="+rate;
        try{
            int min=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
            if(min<=0){log.accept(label+" unsupported minBuffer="+min);return false;}
            track=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(Math.max(min,rate*2/25)).build();
            if(track.getState()!=AudioTrack.STATE_INITIALIZED||!track.setPreferredDevice(device)){log.accept(label+" initialization/preferred device refused");return false;}
            if(!active(m))return false;
            track.play();short[] silence=new short[rate/50];long until=SystemClock.elapsedRealtime()+450;int written=0;
            while(SystemClock.elapsedRealtime()<until&&active(m)){
                int route=type(track.getRoutedDevice());
                if(route>=0&&route!=AudioDeviceInfo.TYPE_TELEPHONY){log.accept(label+" wrong route="+route+"; stopped");return false;}
                int n=track.write(silence,0,silence.length,AudioTrack.WRITE_NON_BLOCKING);
                if(n<0){log.accept(label+" write error="+n);return false;}written+=n;SystemClock.sleep(10);
            }
            int route=type(track.getRoutedDevice());int played=track.getPlaybackHeadPosition();
            log.accept(label+" routedType="+route+" zero samples written="+written+" played="+played);
            return route==AudioDeviceInfo.TYPE_TELEPHONY&&written>0&&played>0&&active(m);
        }catch(Exception e){log.accept(label+" "+e.getClass().getSimpleName());return false;}
        finally{if(track!=null){try{track.stop();}catch(Exception ignored){}try{track.release();}catch(Exception ignored){}}}
    }
}
