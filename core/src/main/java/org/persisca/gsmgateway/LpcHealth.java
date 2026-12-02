package org.persisca.gsmgateway;

import java.util.*;

/** Per authenticated socket; independent of the TLS write lock. Monotonic milliseconds. */
final class LpcHealth {
    static final long HEARTBEAT_GRACE=40000, NOTICE_GRACE=15000, WRITE_GRACE=10000;
    static final int MAX_PENDING=128;
    static final class Pending {
        final long id,at;final String kind;
        Pending(long id,long at,String kind){this.id=id;this.at=at;this.kind=kind;}
    }
    private final Map<Long,Pending> pending=new LinkedHashMap<>();
    private final long started;
    private long lastHeartbeat=-1,rtt=-1,writeStart=-1;
    private String lastCall="none",lastSms="none",lastTest="none";
    LpcHealth(long now){started=now;}
    synchronized void beforeWrite(long now){writeStart=now;}
    synchronized void afterWrite(){writeStart=-1;}
    synchronized boolean track(long id,String kind,long now){
        if(pending.size()>=MAX_PENDING||pending.containsKey(id))return false;
        pending.put(id,new Pending(id,now,kind));return true;
    }
    synchronized void discard(long id){pending.remove(id);}
    synchronized Pending ack(long id,long now){
        Pending p=pending.remove(id);if(p==null)return null;
        if("heartbeat".equals(p.kind)){lastHeartbeat=now;rtt=Math.max(0,now-p.at);}
        else {
            String result="ACK "+Math.max(0,now-p.at)+" ms";
            if("call wake".equals(p.kind))lastCall=result;
            else if("SMS".equals(p.kind))lastSms=result;
            else lastTest=p.kind+" "+result;
        }
        return p;
    }
    synchronized String failure(long now){
        if(writeStart>=0&&now-writeStart>=WRITE_GRACE)return "TLS write stalled";
        if(now-(lastHeartbeat<0?started:lastHeartbeat)>=HEARTBEAT_GRACE)return "heartbeat ACK timeout";
        Iterator<Pending> it=pending.values().iterator();
        while(it.hasNext()){
            Pending p=it.next();
            if("heartbeat".equals(p.kind)){if(now-p.at>=HEARTBEAT_GRACE)it.remove();}
            else if(now-p.at>=NOTICE_GRACE)return p.kind+" ACK timeout id="+p.id;
        }
        return null;
    }
    synchronized boolean responsive(long now){return lastHeartbeat>=0&&now-lastHeartbeat<HEARTBEAT_GRACE;}
    synchronized String summary(long now){
        return "heartbeat "+(lastHeartbeat<0?"awaiting first ACK":Math.max(0,now-lastHeartbeat)/1000+"s ago; RTT "+rtt+" ms")+"; call "+lastCall+"; SMS "+lastSms+"; test "+lastTest+"; UI unverified";
    }
    synchronized boolean pendingNotice(){for(Pending p:pending.values())if(!"heartbeat".equals(p.kind))return true;return false;}
}
