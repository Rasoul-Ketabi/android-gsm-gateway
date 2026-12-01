package org.persisca.gsmgateway;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

public class SmsNotificationRouterTest {
    private static class Channels{
        int uc,push;boolean ucOk=true,pushOk=true;
        boolean uc(){uc++;return ucOk;}
        boolean push(){push++;return pushOk;}
    }
    @Test public void activeUcOnly(){
        SmsNotificationRouter r=new SmsNotificationRouter();Channels c=new Channels();
        assertEquals(SmsNotificationRouter.Route.UC,r.route(1,true,true,true,c::uc,c::push));
        assertEquals(1,c.uc);assertEquals(0,c.push);
    }
    @Test public void staleUcUsesLpcOnly(){
        SmsNotificationRouter r=new SmsNotificationRouter();Channels c=new Channels();
        assertEquals(SmsNotificationRouter.Route.LPC,r.route(1,true,false,true,c::uc,c::push));
        assertEquals(0,c.uc);assertEquals(1,c.push);
    }
    @Test public void noLpcOrPushDisabledUsesUc(){
        SmsNotificationRouter r=new SmsNotificationRouter();Channels c=new Channels();
        assertEquals(SmsNotificationRouter.Route.UC,r.route(1,true,false,false,c::uc,c::push));
        assertEquals(SmsNotificationRouter.Route.UC,r.route(2,false,false,true,c::uc,c::push));
        assertEquals(2,c.uc);assertEquals(0,c.push);
    }
    @Test public void fallbackIfPreferredChannelUnavailable(){
        SmsNotificationRouter r=new SmsNotificationRouter();Channels c=new Channels();c.ucOk=false;
        assertEquals(SmsNotificationRouter.Route.LPC,r.route(1,true,true,true,c::uc,c::push));
        assertEquals(1,c.uc);assertEquals(1,c.push);
        c.ucOk=true;c.pushOk=false;
        assertEquals(SmsNotificationRouter.Route.UC,r.route(2,true,false,true,c::uc,c::push));
        assertEquals(2,c.uc);assertEquals(2,c.push);
    }
    @Test public void noRouteLeavesMessageForRecovery(){
        SmsNotificationRouter r=new SmsNotificationRouter();Channels c=new Channels();c.ucOk=false;c.pushOk=false;
        assertEquals(SmsNotificationRouter.Route.STORED,r.route(1,true,false,true,c::uc,c::push));
        c.pushOk=true;
        assertEquals(SmsNotificationRouter.Route.LPC,r.route(1,true,false,true,c::uc,c::push));
        assertEquals(SmsNotificationRouter.Route.DUPLICATE,r.route(1,true,true,true,c::uc,c::push));
        assertEquals(1,c.uc);assertEquals(2,c.push);
    }
    @Test public void dedupIsByIdNotMessageText(){
        SmsNotificationRouter r=new SmsNotificationRouter();Channels c=new Channels();
        assertEquals(SmsNotificationRouter.Route.UC,r.route(1,true,true,true,c::uc,c::push));
        assertEquals(SmsNotificationRouter.Route.DUPLICATE,r.route(1,true,false,true,c::uc,c::push));
        assertEquals(SmsNotificationRouter.Route.LPC,r.route(2,true,false,true,c::uc,c::push));
        assertEquals(1,c.uc);assertEquals(1,c.push);
    }
    @Test public void freshnessUsesMonotonicAge(){
        assertFalse(SmsNotificationRouter.fresh(100,-1));
        assertFalse(SmsNotificationRouter.fresh(100,101));
        assertTrue(SmsNotificationRouter.fresh(23000,1000));
        assertFalse(SmsNotificationRouter.fresh(23001,1000));
    }
}
