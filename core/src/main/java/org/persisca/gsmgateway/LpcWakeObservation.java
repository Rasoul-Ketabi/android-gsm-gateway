package org.persisca.gsmgateway;

/** Independent of the cellular call's lifetime. SIP evidence is not UI evidence. */
final class LpcWakeObservation {
    static final long DEADLINE_MS=30000;
    final String phone,pnId; final long requestId,started;
    private String result;
    LpcWakeObservation(String phone,String pnId,long requestId,long started){
        this.phone=phone;this.pnId=pnId;this.requestId=requestId;this.started=started;
    }
    synchronized String registered(String p,long now){
        return phone.equals(p)?finish("SIP REGISTER observed",now):null;
    }
    synchronized String response(String pn,int code,long now){
        return pnId.equals(pn)?finish("SIP INVITE response "+code,now):null;
    }
    synchronized String expire(long now){
        return now-started>=DEADLINE_MS?finish("no SIP progress by deadline",now):null;
    }
    synchronized String finish(String reason,long now){
        if(result!=null)return null;
        result=reason;return reason+" after "+Math.max(0,now-started)+"ms";
    }
    synchronized String summary(){return result==null?"awaiting SIP evidence":result;}
}
