package org.persisca.gsmgateway;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class LanPhonebookTest {
 @Test public void selectedIceOnly(){
  String raw="v=0\r\na=candidate:1 1 udp 123 192.168.43.1 5000 typ host\r\na=candidate:2 1 udp 123 10.1.1.1 5000 typ host\r\na=candidate:3 1 udp 123 192.168.43.1 5001 typ relay\r\n";
  String s=LanIce.forAddress(raw,"192.168.43.1");assertTrue(s.contains("a=candidate:1"));assertFalse(s.contains("a=candidate:2"));assertFalse(s.contains("a=candidate:3"));
 }
 @Test public void phonebookCrudAndTenantIsolation()throws Exception{
  Map<String,String> db=new HashMap<>();
  PrivatePhonebook.Storage store=new PrivatePhonebook.Storage(){public String load(String t){return db.getOrDefault(t,"[]");}public void save(String t,String data){db.put(t,data);}};
  PrivatePhonebook p=new PrivatePhonebook("1001",store);
  JSONObject request=new JSONObject().put("display_name","Test contact").put("phonebook","Personal").put("shared","false").put("info",new JSONObject().put("$tel_mobile","+989120000000"));
  String id=p.set("a",request).getString("aid");assertEquals(1,p.list("a",new JSONObject().put("search_text","9120000000")).length());assertEquals(1,p.list("a",new JSONObject().put("search_text","09120000000")).length());assertEquals("Test contact",p.names("a").get("+989120000000"));assertTrue(p.names("b").isEmpty());assertEquals(0,p.list("b",new JSONObject()).length());
  p=new PrivatePhonebook("1001",store);assertEquals("Test contact",p.get("a",new JSONObject().put("aid",id)).getString("display_name"));
  assertEquals(1,p.delete("a",new JSONObject().put("aid",new JSONArray().put(id))).getJSONArray("succeeded").length());assertEquals(0,p.list("a",new JSONObject()).length());
 }
 @Test public void iranIdentityOnly(){
  assertEquals("+989120000000",SmsProtocol.identity("09120000000"));
  assertEquals("+989120000000",SmsProtocol.identity("۰۰۹۸۹۱۲۰۰۰۰۰۰۰"));
  assertEquals("+982112345678",SmsProtocol.identity("02112345678"));
  assertEquals("+12025550123",SmsProtocol.identity("+12025550123"));
  assertEquals("+442071234567",SmsProtocol.identity("+442071234567"));
  assertEquals("0912",SmsProtocol.identity("0912"));
  assertEquals("IrancellTo",SmsProtocol.identity("IrancellTo"));
  assertEquals(SmsProtocol.thread("+989120000000"),SmsProtocol.internalPeer("sms-num-09120000000"));
  assertEquals("09120000000",SmsProtocol.domesticAlias("+989120000000"));
  assertEquals("+12025550123",SmsProtocol.domesticAlias("+12025550123"));
 }
 @Test public void numericWireAlias(){String p=SmsProtocol.thread("+989120000000");assertEquals("+989120000000",SmsProtocol.wirePeer(p));assertEquals(p,SmsProtocol.internalPeer("+989120000000"));assertEquals(p,SmsProtocol.internalPeer(p));}
}
