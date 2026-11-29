package org.persisca.gsmgateway;
import org.junit.Test;
import static org.junit.Assert.*;
public class AudioNegotiationTest {
 @Test public void sessionDirection(){assertEquals("recvonly",AudioSdp.direction("v=0\r\na=recvonly\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\n"));}
 @Test public void mediaOverride(){assertTrue(AudioSdp.bidirectional("a=recvonly\r\nm=audio 9 RTP/SAVPF 111\r\na=sendrecv\r\nm=video 0 RTP/SAVPF 96\r\na=inactive\r\n"));}
 @Test public void rejectedMedia(){assertFalse(AudioSdp.bidirectional("m=audio 0 RTP/SAVPF 111\r\na=sendrecv\r\n"));}
 @Test public void signedGrantSurvivesRestart(){byte[] key=new byte[32];long now=1000000;String token=new SipGrantCodec(key).issue("phone",now);assertTrue(new SipGrantCodec(key).accepts(token,"phone",now+1));assertFalse(new SipGrantCodec(key).accepts(token,"other",now+1));assertFalse(new SipGrantCodec(key).accepts(token,"phone",now+SipGrantCodec.TTL_MS));}
 @Test public void scopedGrantRevokedByPasswordOrCert(){byte[] k=new byte[32];byte[] a=SipGrantCodec.scopedKey(k,"u","pw","cert");String token=new SipGrantCodec(a).issue("p",100);assertFalse(new SipGrantCodec(SipGrantCodec.scopedKey(k,"u","other","cert")).accepts(token,"p",101));assertFalse(new SipGrantCodec(SipGrantCodec.scopedKey(k,"u","pw","newcert")).accepts(token,"p",101));}
 @Test public void tamperedGrantRejected(){byte[] k=new byte[32];SipGrantCodec c=new SipGrantCodec(k);String token=c.issue("p",100);int i=token.lastIndexOf('.')+1;String altered=token.substring(0,i)+(token.charAt(i)=='A'?"B":"A")+token.substring(i+1);assertFalse(c.accepts(altered,"p",101));}
}
