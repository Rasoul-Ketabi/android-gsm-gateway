package org.persisca.gsmgateway;

import android.app.*;
import android.content.Intent;
import android.os.*;
import android.telecom.*;
import java.util.*;

/** System-bound call UI. Works with or without the Gateway network service. */
public final class GatewayInCallService extends InCallService {
    private static final String CHANNEL="gateway-cellular-calls";
    private static final int NOTICE=9001;
    private static GatewayInCallService current;
    private final Map<Call,String> ids=new IdentityHashMap<>();
    private final Call.Callback callback=new Call.Callback(){
        @Override public void onStateChanged(Call c,int state){updateNotice();}
        @Override public void onDetailsChanged(Call c,Call.Details d){updateNotice();}
    };
    @Override public void onCreate(){super.onCreate();current=this;}
    @Override public void onDestroy(){for(Call c:new ArrayList<>(ids.keySet())){c.unregisterCallback(callback);CellularController.removed(c);}ids.clear();if(current==this)current=null;getSystemService(NotificationManager.class).cancel(NOTICE);super.onDestroy();}
    @Override public void onCallAdded(Call c){super.onCallAdded(c);ids.put(c,UUID.randomUUID().toString());CellularController.added(c);c.registerCallback(callback,new Handler(Looper.getMainLooper()));updateNotice();}
    @Override public void onCallRemoved(Call c){c.unregisterCallback(callback);ids.remove(c);CellularController.removed(c);super.onCallRemoved(c);updateNotice();}
    static Call selected(){
        List<Call> calls=CellularController.snapshot();
        for(int state:new int[]{Call.STATE_RINGING,Call.STATE_ACTIVE,Call.STATE_DIALING,Call.STATE_CONNECTING,Call.STATE_HOLDING})for(Call c:calls)if(c.getState()==state)return c;
        return null;
    }
    static CallAudioState audio(){return current==null?null:current.getCallAudioState();}
    static void mute(boolean on){if(current!=null)current.setMuted(on);}
    static void speaker(boolean on){if(current!=null)current.setAudioRoute(on?CallAudioState.ROUTE_SPEAKER:CallAudioState.ROUTE_WIRED_OR_EARPIECE);}
    static void action(String id,String action){
        GatewayInCallService s=current;if(s==null||id==null)return;
        for(Map.Entry<Call,String> e:s.ids.entrySet())if(id.equals(e.getValue())){perform(e.getKey(),action);return;}
    }
    static void perform(Call c,String action){
        if(c==null||!CellularController.owns(c))return;
        int state=c.getState();
        if("answer".equals(action)&&state==Call.STATE_RINGING)CellularController.localAnswer(c);
        else if("decline".equals(action)&&state==Call.STATE_RINGING)c.reject(false,null);
        else if("end".equals(action)&&state!=Call.STATE_RINGING&&state!=Call.STATE_DISCONNECTED&&state!=Call.STATE_DISCONNECTING)c.disconnect();
    }
    static String number(Call c){
        if(c.getDetails().getHandlePresentation()!=TelecomManager.PRESENTATION_ALLOWED)return "";
        android.net.Uri h=c.getDetails().getHandle();return h!=null&&"tel".equals(h.getScheme())?h.getSchemeSpecificPart():"";
    }
    static String name(Call c){
        if(c.getDetails().getHandlePresentation()!=TelecomManager.PRESENTATION_ALLOWED)return "Private number";
        Call.Details d=c.getDetails();String n=d.getContactDisplayName();
        if(n==null||n.trim().isEmpty())n=d.getCallerDisplayName();
        if(n==null||n.trim().isEmpty())n=number(c);
        return n==null||n.isEmpty()?"Unknown caller":n;
    }
    private PendingIntent intent(Call c,String action,int code){
        Intent i=new Intent(this,GatewayCallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if(action!=null){
            String token=ids.get(c);
            i.setData(android.net.Uri.parse("gsmgateway-call:"+token+":"+action));
            i.putExtra("callToken",token).putExtra("callAction",action);
        }
        return PendingIntent.getActivity(this,code,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    }
    private void updateNotice(){
        NotificationManager nm=getSystemService(NotificationManager.class);Call c=selected();
        if(c==null){nm.cancel(NOTICE);return;}
        NotificationChannel ch=new NotificationChannel(CHANNEL,"Cellular calls",NotificationManager.IMPORTANCE_HIGH);
        // Telecom retains responsibility for ringtone and vibration.
        ch.setSound(null,null);nm.createNotificationChannel(ch);
        boolean ringing=c.getState()==Call.STATE_RINGING;PendingIntent open=intent(c,null,0);
        Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_phone_notification)
            .setContentTitle(name(c)).setContentText(ringing?"Incoming cellular call":"Cellular call")
            .setCategory(Notification.CATEGORY_CALL).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open).setVisibility(Notification.VISIBILITY_PRIVATE);
        if(ringing)b.setFullScreenIntent(open,true);
        if(Build.VERSION.SDK_INT>=31){
            Person who=new Person.Builder().setName(name(c)).setImportant(true).build();
            b.setStyle(ringing?Notification.CallStyle.forIncomingCall(who,intent(c,"decline",1),intent(c,"answer",2)):Notification.CallStyle.forOngoingCall(who,intent(c,"end",3)));
        }else if(ringing){
            b.addAction(new Notification.Action.Builder(null,"Decline",intent(c,"decline",1)).build());
            b.addAction(new Notification.Action.Builder(null,"Answer",intent(c,"answer",2)).build());
        }else b.addAction(new Notification.Action.Builder(null,"End call",intent(c,"end",3)).build());
        nm.notify(NOTICE,b.build());
    }
}
