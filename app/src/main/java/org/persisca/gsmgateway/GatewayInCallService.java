package org.persisca.gsmgateway;
import android.app.*;
import android.content.Intent;
import android.os.Build;
import android.telecom.*;
/** System-bound only; normal handset call controls remain available. */
public final class GatewayInCallService extends InCallService {
    private static final String CHANNEL="gateway-cellular-calls";
    private static final int NOTICE=9001;
    @Override public void onCallAdded(Call c){super.onCallAdded(c);CellularController.added(c);updateNotice();}
    @Override public void onCallRemoved(Call c){CellularController.removed(c);super.onCallRemoved(c);updateNotice();}
    private void updateNotice(){
        NotificationManager nm=getSystemService(NotificationManager.class);
        if(CellularController.snapshot().isEmpty()){nm.cancel(NOTICE);return;}
        NotificationChannel ch=new NotificationChannel(CHANNEL,"Cellular calls",NotificationManager.IMPORTANCE_HIGH);
        ch.setSound(null,null);nm.createNotificationChannel(ch);
        Intent i=new Intent(this,GatewayDialerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi=PendingIntent.getActivity(this,0,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        boolean ringing=CellularController.snapshot().stream().anyMatch(c->c.getState()==Call.STATE_RINGING);
        Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(ringing?"Incoming cellular call":"Cellular call controls").setContentText("Tap for answer, reject or hang up on Android")
            .setCategory(Notification.CATEGORY_CALL).setOngoing(true).setContentIntent(pi).setVisibility(Notification.VISIBILITY_PRIVATE);
        if(ringing)b.setFullScreenIntent(pi,true);
        nm.notify(NOTICE,b.build());
    }
}
