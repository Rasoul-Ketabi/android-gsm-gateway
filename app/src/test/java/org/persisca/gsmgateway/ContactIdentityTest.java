package org.persisca.gsmgateway;

import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ContactIdentityTest {
    private PrivatePhonebook book(){
        Map<String,String> db=new HashMap<>();
        return new PrivatePhonebook("1001",new PrivatePhonebook.Storage(){
            public String load(String tenant){return db.getOrDefault(tenant,"[]");}
            public void save(String tenant,String data){db.put(tenant,data);}
        });
    }
    private JSONObject contact(String name,String number)throws Exception{
        return new JSONObject().put("display_name",name).put("phonebook","Personal").put("shared","false").put("info",new JSONObject().put("$tel_mobile",number).put("$tel_extra_1","02112345678"));
    }
    @Test public void aliasesExtraNumbersAndTenant()throws Exception{
        PrivatePhonebook book=book();book.set("a",contact("علی رضایی","09121234567"));book.set("b",contact("Other","+989121234567"));
        ContactIdentity r=new ContactIdentity(book);
        for(String number:new String[]{"09121234567","+989121234567","00989121234567","۰۹۱۲۱۲۳۴۵۶۷","+98 (912) 123-4567"})assertEquals("علی رضایی",r.display("a",number));
        assertEquals("علی رضایی",r.callName("a","+982112345678"));
        assertEquals("Other",r.callName("b","09121234567"));
        assertEquals("09121234567",r.callName("c","09121234567"));
        assertEquals("+12025550123",r.callName("a","+12025550123"));
        assertEquals("IrancellTo",r.display("a","IrancellTo"));
        assertEquals("anonymous",r.callName("a",""));
        assertEquals("09121234567",ContactIdentity.callerNumber("۰۹۱۲۱۲۳۴۵۶۷"));
        assertEquals("anonymous",ContactIdentity.callerNumber(""));
    }
    @Test public void renameAndConflictAreNotStale()throws Exception{
        PrivatePhonebook b=book();String id=b.set("a",contact("Old","09121234567")).getString("aid");
        ContactIdentity r=new ContactIdentity(b);assertEquals("Old",r.display("a","+989121234567"));
        b.set("a",contact("New","09121234567").put("aid",id));assertEquals("New",r.display("a","+989121234567"));
        b.set("a",contact("Another","+989121234567"));assertEquals("09121234567",r.display("a","09121234567"));
    }
    @Test public void privateSmsNotification()throws Exception{
        PrivatePhonebook b=book();b.set("a",contact("علی","09121234567"));ContactIdentity r=new ContactIdentity(b);
        assertEquals("SIM SMS",ContactIdentity.smsNoticeName(r,"a","+989121234567",false));
        assertEquals("علی",ContactIdentity.smsNoticeName(r,"a","+989121234567",true));
        assertEquals("+989121234567",ContactIdentity.smsNoticeName(r,"b","+989121234567",true));
    }
    @Test public void sipNameEscapingAndNumericUri(){
        String name=ContactIdentity.sipDisplay("علی \"رضایی\"\\\r\nInjected: sip:fake@bad <x>","09121234567");
        assertTrue(name.contains("علی"));assertTrue(name.contains("\\\"رضایی\\\""));assertFalse(name.contains("\r"));assertFalse(name.contains("\n"));assertFalse(name.contains("<"));
        assertEquals("09121234567",SipLab.sipUser(name+"<sip:09121234567@gateway.local>;tag=abc"));
        assertEquals("",ContactIdentity.sipDisplay("09121234567","09121234567"));
        assertEquals("",ContactIdentity.sipDisplay("hidden","anonymous"));
        assertEquals("علی‌رضایی",ContactIdentity.cleanName("علی‌رضایی\u202e"));
    }
    @Test public void lpcNameSeparatedFromNumber()throws Exception{
        JSONObject p=LpcServer.callPayload("a_1001_phone1_webphone","1001","a","09121234567","علی رضایی","pn","gateway.local",8443,"test-grant");
        assertEquals("09121234567",p.getString("x_from"));assertEquals("علی رضایی",p.getString("x_displayname"));assertEquals("pn",p.getString("x_pn-id"));
        assertEquals("anonymous",LpcServer.callPayload("p","1001","a","","private name","pn","gateway.local",8443,"test").getString("x_displayname"));
    }
    @Test public void phoneTenantExact(){
        assertEquals("tenant_name",ContactIdentity.tenantForPhone("tenant_name_1001_phone2_webphone","1001"));
        assertEquals("",ContactIdentity.tenantForPhone("_1001_phone1_webphone","1001"));
        assertNull(ContactIdentity.tenantForPhone("tenant_1002_phone1_webphone","1001"));
        assertNull(ContactIdentity.tenantForPhone("tenant_1001_phone9_webphone","1001"));
    }
}
