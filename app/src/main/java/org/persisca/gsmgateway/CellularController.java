package org.persisca.gsmgateway;
import android.content.Context;
import android.app.role.RoleManager;
import android.net.Uri;
import android.os.*;
import android.telecom.*;
import android.telephony.TelephonyManager;
import java.util.*;
import java.util.function.Consumer;

/** Single cellular control session, main-thread confined. Unrelated calls are never disconnected. */
final class CellularController implements GsmControl {
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final Map<Call,String> calls=new LinkedHashMap<>();
    private static final Map<Call,Call.Callback> callbacks=new HashMap<>();
    private static CellularController session;
    private static String pendingId,pendingNumber;
    private static boolean pendingCancelled;
    private final Context context;private final Consumer<String> log;
    private volatile PalProbe pal;
    private volatile boolean enabled;
    CellularController(Context c,Consumer<String> logger){context=c.getApplicationContext();log=logger;}
    static boolean roleHeld(Context c){RoleManager r=c.getSystemService(RoleManager.class);return r!=null&&r.isRoleAvailable(RoleManager.ROLE_DIALER)&&r.isRoleHeld(RoleManager.ROLE_DIALER);}
    void enable(PalProbe p){pal=p;enabled=true;session=this;log.accept("Cellular pilot armed; consult selected media backend");}
    void disable(){enabled=false;pal=null;if(session==this){session=null;if(pendingId!=null)pendingCancelled=true;for(Map.Entry<Call,String> e:calls.entrySet())e.setValue(null);}}
    @Override public boolean place(String id,String number){
        if(!enabled||!GsmControl.ordinaryNumber(number))return false;
        MAIN.post(()->placeMain(id,number));return true;
    }
    private void placeMain(String id,String number){
        if(!enabled||session!=this||!roleHeld(context)||pendingId!=null||!calls.isEmpty()){state(id,3);return;}
        try{
            TelephonyManager tel=context.getSystemService(TelephonyManager.class);
            if(tel==null||tel.isEmergencyNumber(number)){log.accept("Remote emergency or unknown number refused");state(id,3);return;}
            TelecomManager tm=context.getSystemService(TelecomManager.class);
            List<PhoneAccountHandle> accounts=tm.getCallCapablePhoneAccounts();
            List<PhoneAccountHandle> sims=new ArrayList<>();
            for(PhoneAccountHandle h:accounts){PhoneAccount a=tm.getPhoneAccount(h);if(a!=null&&a.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION))sims.add(h);}
            PhoneAccountHandle account=tm.getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_TEL);
            if(!sims.contains(account))account=sims.size()==1?sims.get(0):null;
            if(account==null){log.accept("No unambiguous default SIM account");state(id,3);return;}
            pendingId=id;pendingNumber=number;pendingCancelled=false;
            Bundle extras=new Bundle();extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE,account);
            tm.placeCall(Uri.fromParts("tel",number,null),extras);
            log.accept("Telecom outgoing request placed");
            MAIN.postDelayed(()->{if(id.equals(pendingId)){pendingId=null;pendingNumber=null;pendingCancelled=false;state(id,3);}},15000);
        }catch(Exception e){pendingId=null;pendingNumber=null;pendingCancelled=false;log.accept("Telecom place failed: "+e.getClass().getSimpleName());state(id,3);}
    }
    private void state(String id,int state){PalProbe p=pal;if(enabled&&p!=null)try{p.cellularState(id,state);}catch(Exception e){log.accept("Cellular signaling state failed");}}
    @Override public void answer(String id){MAIN.post(()->{if(!enabled||session!=this)return;Call c=find(id);if(c!=null&&c.getState()==Call.STATE_RINGING){c.answer(android.telecom.VideoProfile.STATE_AUDIO_ONLY);log.accept("Cellular call answered by iPhone");}});}
    @Override public void end(String id,boolean rejectRinging){MAIN.post(()->{
        if(!enabled||session!=this)return;
        if(id.equals(pendingId)){pendingCancelled=true;return;}
        Call c=find(id);if(c==null)return;
        if(c.getState()==Call.STATE_RINGING){if(rejectRinging)c.reject(false,null);}
        else if(c.getState()!=Call.STATE_DISCONNECTED)c.disconnect();
    });}
    private static Call find(String id){for(Map.Entry<Call,String> e:calls.entrySet())if(id.equals(e.getValue()))return e.getKey();return null;}
    private static String number(Call c){Uri h=c.getDetails().getHandle();return h!=null&&"tel".equals(h.getScheme())?h.getSchemeSpecificPart():"";}
    static void added(Call c){
        if(calls.containsKey(c))return;calls.put(c,null);
        Call.Callback cb=new Call.Callback(){@Override public void onStateChanged(Call call,int s){changed(call);}};
        callbacks.put(c,cb);c.registerCallback(cb,MAIN);
        CellularController ctl=session;
        if(ctl!=null&&ctl.enabled&&roleHeld(ctl.context)&&calls.size()==1){
            if(pendingId!=null&&c.getDetails().getCallDirection()==Call.Details.DIRECTION_OUTGOING&&pendingNumber.equals(number(c))){
                String id=pendingId;boolean cancelled=pendingCancelled;pendingId=null;pendingNumber=null;pendingCancelled=false;calls.put(c,id);
                if(cancelled){c.disconnect();return;}
            }else if(c.getState()==Call.STATE_RINGING&&pendingId==null){
                PhoneAccountHandle h=c.getDetails().getAccountHandle();PhoneAccount a=h==null?null:ctl.context.getSystemService(TelecomManager.class).getPhoneAccount(h);
                if(a!=null&&a.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION)){
                    String id=UUID.randomUUID().toString();PalProbe p=ctl.pal;
                    String caller=c.getDetails().getHandlePresentation()==TelecomManager.PRESENTATION_ALLOWED?number(c):"";
                    if(p!=null&&p.cellularIncoming(id,caller)){calls.put(c,id);ctl.log.accept("Incoming cellular call offered to registered iPhone");}
                }
            }
        }
        changed(c);
    }
    static void changed(Call c){
        String id=calls.get(c);CellularController ctl=session;
        if(id==null||ctl==null)return;
        int s=c.getState();
        if(s==Call.STATE_ACTIVE)ctl.state(id,2);
        else if(s==Call.STATE_DIALING||s==Call.STATE_RINGING||s==Call.STATE_CONNECTING)ctl.state(id,1);
        else if(s==Call.STATE_DISCONNECTED||s==Call.STATE_DISCONNECTING)ctl.state(id,3);
    }
    static void removed(Call c){String id=calls.remove(c);Call.Callback cb=callbacks.remove(c);if(cb!=null)c.unregisterCallback(cb);CellularController ctl=session;if(id!=null&&ctl!=null)ctl.state(id,3);}
    static boolean bridged(Call c){return calls.get(c)!=null;}
    static boolean owns(Call c){return calls.containsKey(c);}
    static boolean localAnswer(Call c){
        if(!owns(c)||c.getState()!=Call.STATE_RINGING)return false;
        // Detach first. The remote CANCEL/BYE must never disconnect the handset call.
        String id=calls.put(c,null);CellularController ctl=session;
        if(id!=null&&ctl!=null)ctl.state(id,3);
        // Telecom operations are main-thread confined; late remote Answer/End cannot find a detached id.
        c.answer(VideoProfile.STATE_AUDIO_ONLY);return true;
    }
    static List<Call> snapshot(){return new ArrayList<>(calls.keySet());}
}
