package org.persisca.gsmgateway;
import android.content.*;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
/** Only system SMS_RECEIVED; opt-in; no interception of existing inbox or default SMS role. */
public final class GatewaySmsReceiver extends BroadcastReceiver {
    static final ExecutorService WORK=Executors.newSingleThreadExecutor();
    @Override public void onReceive(Context context,Intent intent){
        if(!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction()))return;
        Context c=context.getApplicationContext();if(!new SettingsVault(c).prefs.getBoolean("smsReceive",false))return;
        PendingResult pending=goAsync();Intent copy=new Intent(intent);
        WORK.execute(()->{try{
            SmsMessage[] messages=Telephony.Sms.Intents.getMessagesFromIntent(copy);if(messages==null||messages.length==0)return;
            String sender=messages[0].getOriginatingAddress();long stamp=messages[0].getTimestampMillis();StringBuilder text=new StringBuilder();MessageDigest hash=MessageDigest.getInstance("SHA-256");
            for(SmsMessage m:messages){if(m==null||!Objects.equals(sender,m.getOriginatingAddress()))return;if(m.getMessageBody()!=null)text.append(m.getMessageBody());byte[] pdu=m.getPdu();if(pdu!=null)hash.update(pdu);}
            SmsChat.Message row=SmsStore.get(c).receive(sender,text.toString(),stamp,android.util.Base64.encodeToString(hash.digest(),android.util.Base64.NO_WRAP));
            if(row!=null){GatewayLog.add(c,"Incoming SIM SMS saved privately");GatewayService.publishSms(row,true);}
        }catch(Exception e){GatewayLog.add(c,"Incoming SMS storage failed: "+e.getClass().getSimpleName());}finally{pending.finish();}});
    }
}
