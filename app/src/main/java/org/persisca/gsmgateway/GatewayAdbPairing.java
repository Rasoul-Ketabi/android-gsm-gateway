package org.persisca.gsmgateway;
import android.app.*;
import android.content.*;
import android.os.*;

public final class GatewayAdbPairing extends Service {
    private static final String CHANNEL="gateway-adb-setup";
    private static final int NOTICE=5301,WORK=5302;
    private volatile boolean busy;
    static String normalize(String s){if(s==null)return null;StringBuilder b=new StringBuilder();for(char c:s.toCharArray()){if(c>='0'&&c<='9')b.append(c);else if(c>='۰'&&c<='۹')b.append((char)('0'+c-'۰'));else if(c>='٠'&&c<='٩')b.append((char)('0'+c-'٠'));else if(!Character.isWhitespace(c)&&c!='-')return null;}return b.length()==6?b.toString():null;}
    static Notification.Builder builder(Context c,String text){
        NotificationManager nm=c.getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Wireless debugging pairing",NotificationManager.IMPORTANCE_HIGH));
        return new Notification.Builder(c,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_data_bluetooth).setContentTitle("GSM Gateway — Wireless debugging").setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setOnlyAlertOnce(true);
    }
    static void prompt(Context c,String text){
        RemoteInput ri=new RemoteInput.Builder("code").setLabel("6-digit pairing code").build();
        Intent i=new Intent(c,Receiver.class);
        PendingIntent p=PendingIntent.getBroadcast(c,53,i,PendingIntent.FLAG_MUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        c.getSystemService(NotificationManager.class).notify(NOTICE,builder(c,text).setOngoing(true).addAction(new Notification.Action.Builder(null,"Enter code",p).addRemoteInput(ri).build()).build());
    }
    static void result(Context c,String s){c.getSystemService(NotificationManager.class).notify(NOTICE,builder(c,s).setAutoCancel(true).build());}
    public static final class Receiver extends BroadcastReceiver{
        @Override public void onReceive(Context c,Intent i){Bundle b=RemoteInput.getResultsFromIntent(i);String code=normalize(b==null?null:String.valueOf(b.getCharSequence("code")));if(code==null){prompt(c,"Enter exactly six digits; keep Settings pairing dialog open.");return;}
            try{c.startForegroundService(new Intent(c,GatewayAdbPairing.class).putExtra("code",code));}catch(Exception e){prompt(c,"Pairing service could not start; reopen Gateway and try again.");}
        }
    }
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(busy)return START_NOT_STICKY;
        try{Notification n=builder(this,"Pairing with local adbd…").setOngoing(true).build();if(Build.VERSION.SDK_INT>=34)startForeground(WORK,n,android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE);else startForeground(WORK,n);}
        catch(Exception e){stopSelf();return START_NOT_STICKY;}
        String code=normalize(i==null?null:i.getStringExtra("code"));if(code==null){stopSelf();return START_NOT_STICKY;}
        busy=true;new Thread(()->{try{LocalAdb a=LocalAdb.get(this);if(!a.pairLocal(code)){prompt(this,"Pairing refused; use a new code and keep the dialog open.");return;}result(this,"Paired. "+(a.checkShell()?"Shell UID 2000 verified.":"Connection not verified; use CHECK ADB."));}
            catch(Exception e){prompt(this,"Pair/connect failed: "+e.getClass().getSimpleName()+". Keep pairing dialog open or retry CHECK ADB.");}
            finally{busy=false;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}},"adb-pair").start();return START_NOT_STICKY;
    }
}
