package org.persisca.gsmgateway;

import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ContactTransferTest{
    static class Memory implements PrivatePhonebook.Storage{
        final Map<String,String> db=new HashMap<>();int writes;boolean fail;
        public String load(String tenant){return db.getOrDefault(tenant,"[]");}
        public void save(String tenant,String data)throws Exception{if(fail)throw new IOException();db.put(tenant,data);writes++;}
    }
    static ContactTransfer.Contact contact(String name,String source,String... nums){return new ContactTransfer.Contact(name,Arrays.asList(nums),source);}
    static List<ContactTransfer.Contact> read(String vcf)throws Exception{return ContactTransfer.read(new ByteArrayInputStream(vcf.getBytes(StandardCharsets.UTF_8)));}
    @Test public void appleVcardAndRoundTrip()throws Exception{
        List<ContactTransfer.Contact> list=read("BEGIN:VCARD\r\nVERSION:3.0\r\nFN:علی\\, رضایی\r\nitem1.TEL;TYPE=CELL:۰۹۱۲۱۲۳۴۵۶۷\r\nTEL;TYPE=HOME:+989121234567\r\nTEL;TYPE=WORK:+12025550123\r\nTEL:+442071234567\r\nTEL:02112345678\r\nEND:VCARD\r\n");
        assertEquals(1,list.size());assertEquals("علی, رضایی",list.get(0).name);assertEquals(4,list.get(0).numbers.size());
        Memory s=new Memory();PrivatePhonebook pb=new PrivatePhonebook("1001",s);
        assertEquals(1,pb.importContacts("t",list,true).added);
        ByteArrayOutputStream out=new ByteArrayOutputStream();ContactTransfer.write(pb.snapshot("t"),out);
        List<ContactTransfer.Contact> again=read(out.toString("UTF-8"));
        assertEquals(list.get(0).name,again.get(0).name);assertEquals(new HashSet<>(list.get(0).numbers),new HashSet<>(again.get(0).numbers));
    }
    @Test public void repeatMergeAndTenantIsolation()throws Exception{
        Memory s=new Memory();PrivatePhonebook pb=new PrivatePhonebook("1001",s);
        pb.editLocal("a","","Manual",Arrays.asList("09121234567"));
        List<ContactTransfer.Contact> input=Arrays.asList(contact("Imported","android:1","+989121234567","+12025550123"));
        assertEquals(1,pb.importContacts("a",input,false).skipped);
        assertEquals(1,pb.importContacts("a",input,true).merged);
        assertEquals(1,pb.count("a"));assertEquals("Manual",pb.names("a").get("+12025550123"));
        int writes=s.writes;assertEquals(1,pb.importContacts("a",input,true).skipped);assertEquals(writes,s.writes);
        assertEquals(0,pb.count("b"));assertTrue(pb.names("b").isEmpty());
        assertEquals(1,new PrivatePhonebook("1001",s).count("a"));
    }
    @Test public void syncUpdatesImportedButManualEditWins()throws Exception{
        Memory s=new Memory();PrivatePhonebook pb=new PrivatePhonebook("1001",s);
        pb.importContacts("a",Arrays.asList(contact("Old","android:1","09121234567")),true);
        assertEquals(1,pb.importContacts("a",Arrays.asList(contact("New","android:1","+989121234567")),true).updated);
        JSONObject row=pb.snapshot("a").getJSONObject(0);
        assertFalse(pb.get("a",new JSONObject().put("aid",row.getString("aid"))).has("source_key"));
        pb.editLocal("a",row.getString("aid"),"Manual",Arrays.asList("09121234567"));
        pb.importContacts("a",Arrays.asList(contact("Changed","android:1","09121234567")),true);
        assertEquals("Manual",pb.names("a").get("+989121234567"));
        pb.importContacts("a",Collections.emptyList(),true);assertEquals(1,pb.count("a"));
    }
    @Test public void conflictingContactsNotMergedAndFailureAtomic()throws Exception{
        Memory s=new Memory();PrivatePhonebook pb=new PrivatePhonebook("1001",s);
        pb.editLocal("a","","One",Arrays.asList("09121234567"));pb.editLocal("a","","Two",Arrays.asList("+12025550123"));
        assertEquals(1,pb.importContacts("a",Arrays.asList(contact("Conflict","","+989121234567","+12025550123")),true).skipped);
        s.fail=true;try{pb.importContacts("a",Arrays.asList(contact("Three","","+442071234567")),true);fail();}catch(IOException expected){}
        assertEquals(2,pb.count("a"));assertFalse(pb.names("a").containsKey("+442071234567"));
    }
    @Test public void foldedAndQuotedPrintable()throws Exception{
        List<ContactTransfer.Contact> data=read("BEGIN:VCARD\nVERSION:2.1\nFN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:=D8=B9=\n=D9=84=DB=8C\nTEL:+98912\n 1234567\nEND:VCARD\n");
        assertEquals("علی",data.get(0).name);assertEquals("+989121234567",data.get(0).numbers.get(0));
    }
    @Test(expected=IOException.class) public void malformedFile()throws Exception{read("BEGIN:VCARD\nFN:bad\n");}
    @Test public void capacityAndPagination()throws Exception{
        Memory s=new Memory();PrivatePhonebook pb=new PrivatePhonebook("1001",s);List<ContactTransfer.Contact> list=new ArrayList<>();
        for(int i=0;i<10000;i++)list.add(contact("Contact "+i,"",String.format(Locale.ROOT,"+1202555%04d",i)));
        assertEquals(10000,pb.importContacts("t",list,true).added);assertEquals(10000,pb.count("t"));
        assertEquals(10,pb.list("t",new JSONObject().put("offset",9990).put("limit",50)).length());
        try{pb.importContacts("t",Arrays.asList(contact("Overflow","","+442071234567")),true);fail();}catch(IllegalStateException expected){}
        assertEquals(10000,pb.count("t"));
    }
}
