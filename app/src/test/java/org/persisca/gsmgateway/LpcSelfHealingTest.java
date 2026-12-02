package org.persisca.gsmgateway;

import org.junit.Test;
import static org.junit.Assert.*;
import java.net.*;
import java.lang.reflect.Field;
import java.util.concurrent.*;
import javax.net.ssl.*;

public class LpcSelfHealingTest {
    @Test public void boundedExponentialRetry(){
        LpcRetryBackoff b=new LpcRetryBackoff();
        long[] want={1000,2000,4000,8000,16000,30000,30000,30000};
        for(long n:want)assertEquals(n,b.next());
        b.reset();assertEquals(1000,b.next());
    }
    @Test public void listenerRecoversOnSamePortWithoutResettingAuthorization()throws Exception{
        InetAddress addr=InetAddress.getByName("127.0.0.1");
        CountDownLatch rebound=new CountDownLatch(1);
        LpcServer s=new LpcServer(addr,0,SSLContext.getDefault(),line->{if(line.startsWith("LPC TLS listener rebound"))rebound.countDown();});
        try{
            int port=s.port();
            s.authorize("_1001_phone1_webphone","test-token","test-voip","test-app");
            s.start();
            Field field=LpcServer.class.getDeclaredField("listener");field.setAccessible(true);
            SSLServerSocket old=(SSLServerSocket)field.get(s);
            old.close();
            assertTrue("listener must automatically rebind",rebound.await(8,TimeUnit.SECONDS));
            assertEquals(port,s.port());assertTrue(s.listenerHealthy());assertNotSame(old,field.get(s));
            assertEquals("_1001_phone1_webphone",s.authorizedPhone());
            try(Socket probe=new Socket()){probe.connect(new InetSocketAddress(addr,port),2000);}
        }finally{s.close();}
        assertFalse(s.listenerHealthy());
    }
    @Test public void observationSurvivesCallLifetimeAndExpiresOnce(){
        LpcWakeObservation w=new LpcWakeObservation("phone","pn",7,1000);
        assertNull(w.expire(30999));
        assertEquals("no SIP progress by deadline after 30000ms",w.expire(31000));
        assertNull(w.expire(31001));assertNull(w.registered("phone",31002));
    }
    @Test public void matchingRegisterIsEvidenceNotNotificationProof(){
        LpcWakeObservation w=new LpcWakeObservation("phone","pn",7,1000);
        assertNull(w.registered("other",1200));
        assertEquals("SIP REGISTER observed after 300ms",w.registered("phone",1300));
        assertNull(w.expire(32000));assertEquals("SIP REGISTER observed",w.summary());
    }
    @Test public void matchingInviteResponseResolvesObservation(){
        LpcWakeObservation w=new LpcWakeObservation("phone","pn",8,100);
        assertNull(w.response("wrong",180,150));
        assertEquals("SIP INVITE response 180 after 100ms",w.response("pn",180,200));
        assertNull(w.expire(40000));
    }
    @Test public void sessionEndAndReplacementAreNotFalseSuccess(){
        LpcWakeObservation w=new LpcWakeObservation("phone","pn",9,100);
        assertEquals("session ended before SIP evidence after 50ms",w.finish("session ended before SIP evidence",150));
        assertNull(w.response("pn",180,200));assertNull(w.expire(40000));
    }
}
