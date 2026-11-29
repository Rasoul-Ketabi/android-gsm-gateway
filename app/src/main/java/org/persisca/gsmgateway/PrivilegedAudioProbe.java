package org.persisca.gsmgateway;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.media.*;
import android.os.Looper;
import android.os.SystemClock;
import java.lang.reflect.*;
import java.util.function.Consumer;

/**
 * Local one-shot diagnostic, launched explicitly by the owner through Magisk.
 * Context initialization adapted from Tether ShellEnv (MIT; see THIRD-PARTY-NOTICES).
 * No server, no file writes, no raw audio output, no system settings changes.
 */
public final class PrivilegedAudioProbe {
    private static final String PREFIX="GSM-PROBE ";
    private static void report(String s){System.out.println(PREFIX+s);System.out.flush();}
    private static void set(Object instance,Class<?> type,String field,Object value)throws Exception{
        Field f=type.getDeclaredField(field);f.setAccessible(true);f.set(instance,value);
    }
    private static Context initialize()throws Exception{
        if(Looper.getMainLooper()==null)Looper.prepareMainLooper();
        Class<?> at=Class.forName("android.app.ActivityThread");
        Constructor<?> ctor=at.getDeclaredConstructor();ctor.setAccessible(true);
        Object thread=ctor.newInstance();set(null,at,"sCurrentActivityThread",thread);
        try{
            Class<?> data=Class.forName("android.app.ActivityThread$AppBindData");
            Constructor<?> c=data.getDeclaredConstructor();c.setAccessible(true);
            Object bind=c.newInstance();ApplicationInfo ai=new ApplicationInfo();ai.packageName="root";ai.uid=0;
            set(bind,data,"appInfo",ai);set(thread,at,"mBoundApplication",bind);
        }catch(Exception e){report("AppBindData workaround unavailable: "+e.getClass().getSimpleName());}
        try{
            Class<?> cc=Class.forName("android.app.ConfigurationController"), internal=Class.forName("android.app.ActivityThreadInternal");
            Constructor<?> c=cc.getDeclaredConstructor(internal);c.setAccessible(true);set(thread,at,"mConfigurationController",c.newInstance(thread));
        }catch(Exception ignored){}
        Method m=at.getDeclaredMethod("getSystemContext");m.setAccessible(true);
        return new ContextWrapper((Context)m.invoke(thread)){
            @Override public String getPackageName(){return "root";}
            @Override public String getOpPackageName(){return "root";}
            @Override public Context getApplicationContext(){return this;}
            @Override public ApplicationInfo getApplicationInfo(){ApplicationInfo ai=new ApplicationInfo(super.getApplicationInfo());ai.targetSdkVersion=android.os.Build.VERSION.SDK_INT;return ai;}
            @android.annotation.TargetApi(31) @Override public android.content.AttributionSource getAttributionSource(){return new android.content.AttributionSource.Builder(0).setPackageName("root").build();}
        };
    }
    public static void main(String[] args){
        // A bounded one-shot process even if a vendor audio API hangs.
        Thread watchdog=new Thread(()->{SystemClock.sleep(12000);report("Helper watchdog expired");Runtime.getRuntime().halt(124);},"root-probe-timeout");watchdog.setDaemon(true);watchdog.start();
        int uid=android.os.Process.myUid();report("Helper actual UID="+uid);
        if(uid!=0||args.length!=1||(!args[0].equals("mic")&&!args[0].equals("gsm"))){report("Root UID or explicit mode required");System.exit(2);return;}
        try{
            Context context=initialize();AudioManager manager;
            try{Constructor<AudioManager> ctor=AudioManager.class.getDeclaredConstructor(Context.class);ctor.setAccessible(true);manager=ctor.newInstance(context);}
            catch(Exception e){manager=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);}
            int mode=manager.getMode();report("Audio mode="+mode);
            if(args[0].equals("mic")){
                if(mode==AudioManager.MODE_IN_CALL){report("End cellular call before microphone probe");System.exit(3);return;}
                AudioInputProbe.Choice choice=AudioInputProbe.choose(MediaRecorder.AudioSource.MIC,0,PrivilegedAudioProbe::report);
                report(choice==null?"Root microphone: no readable profile":"Root microphone readable: source="+choice.source+" rate="+choice.rate);
            }else{
                if(mode!=AudioManager.MODE_IN_CALL){report("No active cellular call in MODE_IN_CALL; test skipped");System.exit(3);return;}
                boolean telephonyOut=false,telephonyIn=false;
                for(AudioDeviceInfo d:manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS))if(d.getType()==AudioDeviceInfo.TYPE_TELEPHONY)telephonyOut=true;
                for(AudioDeviceInfo d:manager.getDevices(AudioManager.GET_DEVICES_INPUTS))if(d.getType()==AudioDeviceInfo.TYPE_TELEPHONY)telephonyIn=true;
                report("Telephony input declared="+telephonyIn+" output declared="+telephonyOut);
                // Only capture aggregate counts from a user-initiated test call. No injection or mute.
                boolean readable=false;
                outer:for(int rate:new int[]{48000,44100,32000,16000,8000})for(int source:new int[]{MediaRecorder.AudioSource.VOICE_DOWNLINK,MediaRecorder.AudioSource.VOICE_CALL}){
                    if(manager.getMode()!=AudioManager.MODE_IN_CALL){report("Cellular call ended; test stopped");break outer;}
                    if(AudioInputProbe.test(source,rate,PrivilegedAudioProbe::report)){report("Root cellular capture readable: source="+source+" rate="+rate+"; nonzero peak needed to confirm signal");readable=true;break outer;}
                }
                if(!readable)report("Root cellular capture: no readable profile");
                report("Uplink injection not tested; declared route is not proof of working injection");
            }
            report("Helper finished");System.exit(0);
        }catch(Throwable e){report("Helper failed: "+e.getClass().getSimpleName());System.exit(1);}
    }
}
