package org.persisca.gsmgateway;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
public class DiagnosticJournalTest {
 @Rule public TemporaryFolder folder=new TemporaryFolder();
 private String export(DiagnosticJournal j)throws Exception{ByteArrayOutputStream o=new ByteArrayOutputStream();j.exportTo(o);return o.toString("UTF-8");}
 @Test public void persistsAcrossInstances()throws Exception{File d=folder.newFolder();new DiagnosticJournal(d,4096).append("SIP registered");assertTrue(export(new DiagnosticJournal(d,4096)).contains("SIP registered"));}
 @Test public void redactsSecretsAndIp()throws Exception{DiagnosticJournal j=new DiagnosticJournal(folder.newFolder(),4096);j.append("Bearer abc123 password=secret device_id=token123 192.168.2.104");String s=export(j);for(String x:new String[]{"abc123","secret","token123","192.168.2.104"})assertFalse(s.contains(x));assertTrue(s.contains("[redacted]"));}
 @Test public void boundedRotation()throws Exception{File d=folder.newFolder();DiagnosticJournal j=new DiagnosticJournal(d,4096);for(int i=0;i<100;i++)j.append("entry "+i+" "+"x".repeat(300));long total=0;for(File f:d.listFiles())total+=f.length();assertTrue(total<=8192);assertTrue(export(j).contains("entry 99"));assertFalse(export(j).contains("entry 0 "));}
 @Test public void clear()throws Exception{DiagnosticJournal j=new DiagnosticJournal(folder.newFolder(),4096);j.append("old event");j.clear();assertFalse(export(j).contains("old event"));}
}
