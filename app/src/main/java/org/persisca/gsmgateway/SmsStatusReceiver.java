package org.persisca.gsmgateway;
import android.app.Activity;
import android.content.*;
import android.telephony.SmsMessage;
public final class SmsStatusReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context ctx,Intent i){
        String action=i.getAction();boolean delivery="org.persisca.gsmgateway.SMS_DELIVERY".equals(action);
        if(!delivery&&!"org.persisca.gsmgateway.SMS_SENT".equals(action))return;
        if(i.getData()==null||!"gsmgateway".equals(i.getData().getScheme())||!"receipt".equals(i.getData().getHost())||i.getData().getPathSegments().size()!=2)return;
        long id;int part;try{id=Long.parseLong(i.getData().getPathSegments().get(0));part=Integer.parseInt(i.getData().getPathSegments().get(1));}catch(Exception e){return;}
        boolean ok=getResultCode()==Activity.RESULT_OK,verified=false;
        if(delivery&&ok)try{byte[] pdu=i.getByteArrayExtra("pdu");String format=i.getStringExtra("format");if(pdu!=null&&format!=null){SmsMessage report=SmsMessage.createFromPdu(pdu,format);if(report!=null&&report.isStatusReportMessage()&&"3gpp".equals(format)){int s=report.getStatus();verified=s>=0&&s<32;}}}catch(Exception ignored){}
        final boolean confirmed=verified;Context c=ctx.getApplicationContext();PendingResult pending=goAsync();
        GatewaySmsReceiver.WORK.execute(()->{try{SmsChat.Message m=SmsStore.get(c).receipt(id,part,delivery,ok,confirmed);if(m!=null){GatewayLog.add(c,"SMS carrier status updated");GatewayService.publishSms(m,false);}}catch(Exception e){GatewayLog.add(c,"SMS result storage failed: "+e.getClass().getSimpleName());}finally{pending.finish();}});
    }
}
