package org.persisca.gsmgateway;
import java.io.*;
import java.util.Base64;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class LpcProtocolTest {
 @Test public void littleEndianFrameAndEnvelope()throws Exception{
   JSONObject body=new JSONObject().put("count",7);
   JSONObject req=LpcServer.request(42,4,body);
   ByteArrayOutputStream buf=new ByteArrayOutputStream();LpcServer.write(new DataOutputStream(buf),req);
   byte[] b=buf.toByteArray();assertEquals(b.length-4,(b[0]&255)|((b[1]&255)<<8)|((b[2]&255)<<16)|((b[3]&255)<<24));
   JSONObject decoded=LpcServer.read(new DataInputStream(new ByteArrayInputStream(b)));
   assertEquals(42,decoded.getLong("requestIdentifier"));assertEquals("request",decoded.getString("command"));
   JSONObject payload=decoded.getJSONObject("payload");assertEquals(4,payload.getInt("codingKey"));
   assertEquals(7,new JSONObject(new String(Base64.getDecoder().decode(payload.getString("data")),java.nio.charset.StandardCharsets.UTF_8)).getInt("count"));
 }
 @Test public void ackOmitsPayload()throws Exception{JSONObject a=LpcServer.ack(4294967294L);assertEquals("acknowledge",a.getString("command"));assertFalse(a.has("payload"));}
 @Test(expected=IOException.class) public void rejectsOversize()throws Exception{LpcServer.read(new DataInputStream(new ByteArrayInputStream(new byte[]{1,0,1,0})));}
 @Test public void tokenComparison(){assertTrue(LpcServer.constant("test","test"));assertFalse(LpcServer.constant("test","wrong"));}
}
