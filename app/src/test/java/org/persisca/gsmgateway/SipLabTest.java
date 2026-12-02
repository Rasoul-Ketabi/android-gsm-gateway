package org.persisca.gsmgateway;
import org.junit.Test;
import static org.junit.Assert.*;
public class SipLabTest {
 private String req(String method,String extra,String body){return method+" sip:gateway.home.arpa SIP/2.0\r\nVia: SIP/2.0/WSS test.invalid;branch=z9hG4bKtest\r\nFrom: <sip:_1001_phone1_webphone@gateway.home.arpa>;tag=abc\r\nTo: <sip:_1001_phone1_webphone@gateway.home.arpa>\r\nCall-ID: test-id\r\nCSeq: 1 "+method+"\r\n"+extra+"Content-Length: "+body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length+"\r\n\r\n"+body;}
 @Test public void registerResponse(){SipLab.Request r=new SipLab.Request(req("REGISTER","Contact: <sip:test@test.invalid>;expires=600\r\n",""));assertEquals(600,SipLab.expiry(r));assertEquals("_1001_phone1_webphone",SipLab.sipUser(r.one("from")));String s=SipLab.response(r,200,"OK","Contact: <sip:test@test.invalid>;expires=600\r\n");assertTrue(s.startsWith("SIP/2.0 200 OK"));assertTrue(s.contains("Call-ID: test-id\r\n"));assertTrue(s.contains(";tag="));}
 @Test public void expiryCapped(){assertEquals(3600,SipLab.expiry(new SipLab.Request(req("REGISTER","Expires: 1296000\r\n",""))));}
 @Test public void unregister(){assertEquals(0,SipLab.expiry(new SipLab.Request(req("REGISTER","Contact: *\r\nExpires: 0\r\n",""))));}
 @Test(expected=IllegalArgumentException.class) public void duplicateIdentity(){new SipLab.Request(req("REGISTER","From: <sip:other@test>\r\n",""));}
 @Test(expected=IllegalArgumentException.class) public void badBodyLength(){new SipLab.Request(req("INVITE","","abc").replace("Content-Length: 3","Content-Length: 2"));}
 @Test public void tokenUnique(){SipLab lab=new SipLab(x->{});String a=lab.issue("a"),b=lab.issue("a");assertTrue(a.startsWith("Bearer "));assertNotEquals(a,b);}

 @Test public void sdpBodyLength(){String sdp="v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=fingerprint:sha-256 AA:BB\r\na=ice-ufrag:abc\r\n";SipLab.Request r=new SipLab.Request(req("INVITE","Content-Type: application/sdp\r\n",sdp));assertEquals(sdp,r.body);assertTrue(SipLab.audioSdp(r.body));String ans=SipLab.response(r,200,"OK","",sdp);assertTrue(ans.endsWith(sdp));assertTrue(ans.contains("Content-Length: "+sdp.getBytes(java.nio.charset.StandardCharsets.UTF_8).length+"\r\n"));}
 @Test public void handsetAnswerAbandonsPendingWakeWithoutEndingGsm(){
    SipLab lab=new SipLab(x->{});java.util.concurrent.atomic.AtomicInteger remoteEnds=new java.util.concurrent.atomic.AtomicInteger();
    lab.configureGsm(new GsmControl(){
        public boolean place(String id,String n){return true;}
        public void answer(String id){}
        public void end(String id,boolean reject){remoteEnds.incrementAndGet();}
    },()->null);
    try{
        assertTrue(lab.beginWake("first","anonymous","phone","pn"));assertTrue(lab.wakeStillRelevant("first","pn"));assertFalse(lab.wakeStillRelevant("first","other"));
        lab.gsmState("first",3);
        assertFalse(lab.wakeStillRelevant("first","pn"));assertTrue(lab.beginWake("second","anonymous","phone","pn2"));
        assertEquals(0,remoteEnds.get());
    }finally{lab.shutdown();}
 }
 @Test public void rejectsUnsupportedMedia(){assertFalse(SipLab.audioSdp("m=audio 9 RTP/AVP 0"));assertFalse(SipLab.audioSdp("m=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=fingerprint:sha-256 aa\r\na=ice-ufrag:x\r\nm=video 9 UDP/TLS/RTP/SAVPF 96"));}
}
