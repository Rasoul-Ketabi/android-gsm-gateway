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
    private static String identity(){return android.os.Process.myUid()==2000?"com.android.shell":"root";}
    static Context initialize(Consumer<String> logger)throws Exception{
        if(Looper.getMainLooper()==null)Looper.prepareMainLooper();
        Class<?> at=Class.forName("android.app.ActivityThread");
        Constructor<?> ctor=at.getDeclaredConstructor();ctor.setAccessible(true);
        Object thread=ctor.newInstance();set(null,at,"sCurrentActivityThread",thread);
        try{
            Class<?> data=Class.forName("android.app.ActivityThread$AppBindData");
            Constructor<?> c=data.getDeclaredConstructor();c.setAccessible(true);
            Object bind=c.newInstance();ApplicationInfo ai=new ApplicationInfo();ai.packageName=identity();ai.uid=android.os.Process.myUid();
            set(bind,data,"appInfo",ai);set(thread,at,"mBoundApplication",bind);
        }catch(Exception e){logger.accept("AppBindData workaround unavailable: "+e.getClass().getSimpleName());}
        try{
            Class<?> cc=Class.forName("android.app.ConfigurationController"), internal=Class.forName("android.app.ActivityThreadInternal");
            Constructor<?> c=cc.getDeclaredConstructor(internal);c.setAccessible(true);set(thread,at,"mConfigurationController",c.newInstance(thread));
        }catch(Exception ignored){}
        Method m=at.getDeclaredMethod("getSystemContext");m.setAccessible(true);
        return new ContextWrapper((Context)m.invoke(thread)){
            @Override public String getPackageName(){return identity();}
            @Override public String getOpPackageName(){return "root";}
            @Override public Context getApplicationContext(){return this;}
            @Override public ApplicationInfo getApplicationInfo(){ApplicationInfo ai=new ApplicationInfo(super.getApplicationInfo());ai.targetSdkVersion=android.os.Build.VERSION.SDK_INT;return ai;}
            @android.annotation.TargetApi(31) @Override public android.content.AttributionSource getAttributionSource(){return new android.content.AttributionSource.Builder(android.os.Process.myUid()).setPackageName(identity()).build();}
        };
    }
    static AudioManager manager(Context context){
        try{Constructor<AudioManager> ctor=AudioManager.class.getDeclaredConstructor(Context.class);ctor.setAccessible(true);return ctor.newInstance(context);}
        catch(Exception e){return (AudioManager)context.getSystemService(Context.AUDIO_SERVICE);}
    }
    public static void main(String[] args){
        // A bounded one-shot process even if a vendor audio API hangs.
        Thread watchdog=new Thread(()->{SystemClock.sleep(20000);report("Helper watchdog expired");Runtime.getRuntime().halt(124);},"root-probe-timeout");watchdog.setDaemon(true);watchdog.start();
        int uid=android.os.Process.myUid();report("Helper actual UID="+uid);
        if(uid!=0||args.length!=1||(!args[0].equals("mic")&&!args[0].equals("gsm"))){report("Root UID or explicit mode required");System.exit(2);return;}
        try{
            Context context=initialize(PrivilegedAudioProbe::report);AudioManager manager=manager(context);
            int mode=manager.getMode();report("Audio mode="+mode);
            if(args[0].equals("mic")){
                if(mode==AudioManager.MODE_IN_CALL){report("End cellular call before microphone probe");System.exit(3);return;}
                AudioInputProbe.Choice choice=AudioInputProbe.choose(MediaRecorder.AudioSource.MIC,0,PrivilegedAudioProbe::report);
                report(choice==null?"Root microphone: no readable profile":"Root microphone readable: source="+choice.source+" rate="+choice.rate);
            }else{
                if(mode!=AudioManager.MODE_IN_CALL){report("No active cellular call in MODE_IN_CALL; test skipped");System.exit(3);return;}
                CellularRouteProbe.run(context,manager,PrivilegedAudioProbe::report);
            }
            report("Helper finished");System.exit(0);
        }catch(Throwable e){report("Helper failed: "+e.getClass().getSimpleName());System.exit(1);}
    }
}
