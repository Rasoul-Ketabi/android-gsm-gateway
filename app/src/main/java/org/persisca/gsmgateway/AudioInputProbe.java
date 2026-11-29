package org.persisca.gsmgateway;
import android.media.*;
import android.os.SystemClock;
import java.util.function.Consumer;
final class AudioInputProbe {
 static final class Choice {final int source,rate;Choice(int s,int r){source=s;rate=r;}}
 static Choice choose(int preferred,int forcedRate,Consumer<String> log){
  int[] sources={preferred,MediaRecorder.AudioSource.MIC,MediaRecorder.AudioSource.VOICE_COMMUNICATION,MediaRecorder.AudioSource.VOICE_RECOGNITION};
  int[] rates=forcedRate==0?new int[]{48000,44100,32000,16000,8000}:new int[]{forcedRate};
  java.util.HashSet<Integer> seen=new java.util.HashSet<>();
  for(int rate:rates){seen.clear();for(int source:sources){if(!seen.add(source))continue;
   if(Thread.currentThread().isInterrupted())throw new IllegalStateException("Audio probe cancelled");
   if(test(source,rate,log))return new Choice(source,rate);
  }}
  throw new IllegalStateException("No usable AudioRecord input profile");
 }
 private static boolean test(int source,int rate,Consumer<String> log){
  AudioRecord record=null;String p="Audio probe source="+source+" rate="+rate;
  try{
   int min=AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
   if(min<=0){log.accept(p+" minBuffer="+min);return false;}
   int bytes=Math.max(min*2,rate*2/25);
   record=new AudioRecord(source,rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,bytes);
   if(record.getState()!=AudioRecord.STATE_INITIALIZED){log.accept(p+" not initialized");return false;}
   record.startRecording();
   if(record.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING){log.accept(p+" start failed");return false;}
   short[] samples=new short[rate/50];long until=SystemClock.elapsedRealtime()+250;int total=0,peak=0;
   while(SystemClock.elapsedRealtime()<until&&!Thread.currentThread().isInterrupted()){
    int n=record.read(samples,0,samples.length,AudioRecord.READ_NON_BLOCKING);
    if(n<0){log.accept(p+" read error="+n);return false;}
    for(int i=0;i<n;i++)peak=Math.max(peak,Math.abs((int)samples[i]));total+=n;
    if(total>=rate/25)break;SystemClock.sleep(10);
   }
   log.accept(p+" samples="+total+" peak="+peak+" buffer="+bytes);return total>=rate/50;
  }catch(Exception e){log.accept(p+" "+e.getClass().getSimpleName());return false;}
  finally{if(record!=null){try{record.stop();}catch(Exception ignored){}try{record.release();}catch(Exception ignored){}}}
 }
}
