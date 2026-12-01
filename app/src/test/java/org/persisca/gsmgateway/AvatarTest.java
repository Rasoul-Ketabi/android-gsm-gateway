package org.persisca.gsmgateway;

import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class AvatarTest {
    @Test public void tokenScopeReplacementAndRevocation(){
        AvatarTickets t=new AvatarTickets();AvatarTickets.Image first=new AvatarTickets.Image(new byte[]{1,2},"image/png");
        String a=t.issue("tenant1","peer",first),b=t.issue("tenant2","peer",first);
        assertTrue(a.matches("[A-Za-z0-9_-]{32}"));assertNotEquals(a,b);
        assertEquals(a,t.issue("tenant1","peer",first));assertArrayEquals(new byte[]{1,2},t.get(a).bytes);
        String changed=t.issue("tenant1","peer",new AvatarTickets.Image(new byte[]{3},"image/jpeg"));
        assertNull(t.get(a));assertNotEquals(a,changed);assertEquals("image/jpeg",t.get(changed).type);
        t.revoke("tenant1");assertNull(t.get(changed));assertNotNull(t.get(b));t.clear();assertNull(t.get(b));
    }
    @Test public void onlyExactGetCapabilityPath(){
        String token="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdef";
        assertEquals(32,token.length());assertEquals(token,AvatarHttps.token("GET /avatar/"+token+" HTTP/1.1\r\nHost: test\r\n\r\n"));
        assertNull(AvatarHttps.token("GET /avatar/"+token+"?extra=1 HTTP/1.1\r\n\r\n"));
        assertNull(AvatarHttps.token("POST /avatar/"+token+" HTTP/1.1\r\n\r\n"));
        assertNull(AvatarHttps.token("GET /avatar/../../secret HTTP/1.1\r\n\r\n"));
        assertNull(AvatarHttps.token("GET /img/noimage.png HTTP/1.1\r\n\r\n"));
    }
    @Test public void privatePhotoMergeAndClear()throws Exception{
        ContactTransferTest.Memory s=new ContactTransferTest.Memory();PrivatePhonebook pb=new PrivatePhonebook("1001",s);
        String photo="AQIDBA==";
        pb.importContacts("a",Arrays.asList(new ContactTransfer.Contact("Contact",Arrays.asList("09121234567"),"android:x",photo)),true);
        assertEquals(photo,pb.photo("a","+989121234567"));assertEquals("",pb.photo("b","+989121234567"));
        JSONObject row=pb.snapshot("a").getJSONObject(0);
        JSONObject request=new JSONObject().put("aid",row.getString("aid"));
        assertFalse(pb.get("a",request).has("avatar_photo"));
        request.put("display_name","Renamed").put("info",row.getJSONObject("info"));
        assertFalse(pb.set("a",request).has("avatar_photo"));assertEquals(photo,pb.photo("a","09121234567"));
        assertEquals(1,pb.clearPhotos("a"));assertEquals("",pb.photo("a","09121234567"));assertEquals(1,pb.count("a"));
    }
    @Test public void imageBoundAndTicketEviction(){
        AvatarTickets t=new AvatarTickets();AvatarTickets.Image image=new AvatarTickets.Image(new byte[]{1},"image/png");
        String first=t.issue("a","first",image);for(int i=0;i<512;i++)t.issue("a","p"+i,image);assertNull(t.get(first));
        try{new AvatarTickets.Image(new byte[65537],"image/png");fail();}catch(IllegalArgumentException expected){}
        try{new AvatarTickets.Image(new byte[]{1},"text/html");fail();}catch(IllegalArgumentException expected){}
    }
}
