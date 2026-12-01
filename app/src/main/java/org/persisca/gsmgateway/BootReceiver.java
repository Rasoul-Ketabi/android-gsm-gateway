package org.persisca.gsmgateway;
import android.app.*;
import android.content.*;
import android.os.Build;
/** Starts only after unlock, opt-in and previously running; recent microphone restrictions require a user tap. */
public final class BootReceiver extends BroadcastReceiver{
    @Override public void onReceive(Context c,Intent i){
        if(!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()))return;
        SettingsVault v=new SettingsVault(c);
        if(!v.prefs.getBoolean("bootStart",false)||!v.prefs.getBoolean("gatewayWanted",false))return;
        if(Build.VERSION.SDK_INT<34&&v.prefs.getBoolean("gsmPilot",false)&&v.prefs.getInt("gsmAudio",0)!=0){
            try{c.startForegroundService(new Intent(c,GatewayService.class).setAction(GatewayService.BOOT));GatewayLog.add(c,"Gateway boot recovery requested");return;}catch(Exception ignored){}
        }remind(c);
    }
    static void remind(Context c){
        try{
            NotificationManager nm=c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("gateway-recovery","Gateway recovery",NotificationManager.IMPORTANCE_HIGH));
            PendingIntent pi=PendingIntent.getActivity(c,91,new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            nm.notify(6201,new Notification.Builder(c,"gateway-recovery").setSmallIcon(android.R.drawable.stat_sys_phone_call).setContentTitle("Restart GSM Gateway").setContentText("Open Gateway and tap Start to restore your local connection.").setContentIntent(pi).setAutoCancel(true).build());
        }catch(Exception ignored){}
    }
}
