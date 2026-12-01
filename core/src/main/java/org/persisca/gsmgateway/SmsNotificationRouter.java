package org.persisca.gsmgateway;

import java.util.*;
import java.util.function.BooleanSupplier;

/** One immediate route per stored SMS. A queued frame is not proof of notification display. */
final class SmsNotificationRouter {
    static final long UC_FRESH_MS=22000L;
    static final int MAX_RECENT=512;
    enum Route { UC, LPC, STORED, DUPLICATE }
    private final Set<Long> routed=new LinkedHashSet<>();
    static boolean fresh(long now,long last){return last>=0&&now>=last&&now-last<=UC_FRESH_MS;}
    synchronized Route route(long id,boolean allowPush,boolean freshUc,boolean lpcAvailable,
                             BooleanSupplier liveUc,BooleanSupplier push){
        if(routed.contains(id))return Route.DUPLICATE;
        Route selected;
        if(!allowPush||freshUc||!lpcAvailable){
            if(liveUc.getAsBoolean())selected=Route.UC;
            else if(allowPush&&lpcAvailable&&push.getAsBoolean())selected=Route.LPC;
            else selected=Route.STORED;
        }else{
            // A socket may remain open long after JS timers have suspended.
            if(push.getAsBoolean())selected=Route.LPC;
            else if(liveUc.getAsBoolean())selected=Route.UC;
            else selected=Route.STORED;
        }
        // Never deduplicate by body or number; separate identical SMS remain separate.
        // Do not suppress a later explicit retry if no route accepted the frame.
        if(selected!=Route.STORED){
            routed.add(id);
            if(routed.size()>MAX_RECENT)routed.remove(routed.iterator().next());
        }
        return selected;
    }
}
