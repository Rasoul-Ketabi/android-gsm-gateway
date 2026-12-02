package org.persisca.gsmgateway;

import org.junit.Test;
import static org.junit.Assert.*;

public class LpcHealthTest {
 @Test public void actualMatchingHeartbeatRequired(){
    LpcHealth h=new LpcHealth(1000);
    assertFalse(h.responsive(1001));
    assertTrue(h.track(1,"heartbeat",1100));
    assertNull(h.ack(2,1200));
    assertFalse(h.responsive(1200));
    assertEquals("heartbeat",h.ack(1,1234).kind);
    assertTrue(h.responsive(1234));
    assertTrue(h.summary(2234).contains("RTT 134 ms"));
    assertNull(h.ack(1,1300));
    assertNull(h.failure(41233));
    assertEquals("heartbeat ACK timeout",h.failure(41234));
 }
 @Test public void missingInitialHeartbeatDetected(){
    LpcHealth h=new LpcHealth(0);
    assertNull(h.failure(39999));
    assertEquals("heartbeat ACK timeout",h.failure(40000));
 }
 @Test public void smsAckTimeoutDespiteHealthyHeartbeat(){
    LpcHealth h=new LpcHealth(0);
    assertTrue(h.track(10,"SMS",1000));
    h.track(11,"heartbeat",10000);h.ack(11,10100);
    assertTrue(h.responsive(16000));
    assertNull(h.failure(15999));
    assertEquals("SMS ACK timeout id=10",h.failure(16000));
 }
 @Test public void independentNoticeAcks(){
    LpcHealth h=new LpcHealth(0);h.track(1,"call wake",100);h.track(2,"SMS",200);
    assertTrue(h.pendingNotice());
    assertEquals("SMS",h.ack(2,300).kind);
    assertTrue(h.pendingNotice());
    h.ack(1,400);
    assertFalse(h.pendingNotice());
    assertTrue(h.summary(500).contains("call ACK 300 ms; SMS ACK 100 ms"));
    assertFalse(h.responsive(500));
    assertNull(h.failure(15000));
 }
 @Test public void independentWriteDeadline(){
    LpcHealth h=new LpcHealth(0);h.beforeWrite(1000);
    assertNull(h.failure(10999));
    assertEquals("TLS write stalled",h.failure(11000));
    h.afterWrite();assertNull(h.failure(11000));
 }
 @Test public void tracksBoundedAndDiscardsFailedWrites(){
    LpcHealth h=new LpcHealth(0);
    for(int j=0;j<LpcHealth.MAX_PENDING;j++)assertTrue(h.track(j,"SMS",100));
    assertFalse(h.track(0,"SMS",100));assertFalse(h.track(999,"SMS",100));
    h.discard(0);assertTrue(h.track(999,"SMS",100));assertNull(h.ack(0,200));
 }
 @Test public void acknowledgementsNeverCrossSessions(){
    LpcHealth first=new LpcHealth(0),second=new LpcHealth(100);
    first.track(17,"heartbeat",10);assertNull(second.ack(17,200));
    assertFalse(second.responsive(200));assertNotNull(first.ack(17,210));
    assertTrue(first.responsive(210));
 }
 @Test public void oldMissedHeartbeatsDoNotForceRecoveryWhenNewAckWorks(){
    LpcHealth h=new LpcHealth(0);h.track(1,"heartbeat",100);
    h.track(2,"heartbeat",30000);h.ack(2,30100);
    assertNull(h.failure(40100));assertNull(h.ack(1,40200));
    assertTrue(h.responsive(40200));
 }
}
