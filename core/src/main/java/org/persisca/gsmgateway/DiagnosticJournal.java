package org.persisca.gsmgateway;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Instant;

/** Bounded, app-private diagnostic history. Never collects device-wide logcat or audio. */
final class DiagnosticJournal {
    private final File current, previous;
    private final int limit;
    DiagnosticJournal(File dir,int maxBytes){
        if(maxBytes<4096)throw new IllegalArgumentException();
        current=new File(dir,"gateway-diagnostics.log");previous=new File(dir,"gateway-diagnostics.previous.log");limit=maxBytes;
    }
    static String safeLine(String value){
        String s=value.replace('\r',' ').replace('\n',' ').replace('\t',' ');
        // Defense in depth: current call sites already log fixed labels, not raw protocol data.
        s=s.replaceAll("(?i)Bearer\\s+[^\\s,;]+","Bearer [redacted]");
        s=s.replaceAll("(?i)(login_password|password|authorization|device_id(?:_voip)?|token|keyhash)\\s*[:=]\\s*[^\\s&,;]+","$1=[redacted]");
        s=s.replaceAll("(?i)(?:wss?|https?)://[^\\s]+","[URL redacted]");
        s=s.replaceAll("\\b(?:[0-9]{1,3}\\.){3}[0-9]{1,3}\\b","[IP]");
        return s.length()>2048?s.substring(0,2048)+" [truncated]":s;
    }
    synchronized String append(String message)throws IOException{
        String line=Instant.now().toString()+" "+safeLine(message);
        byte[] bytes=(line+"\n").getBytes(StandardCharsets.UTF_8);
        if(bytes.length>limit)throw new IOException("Log entry too large");
        if(current.length()+bytes.length>limit&&current.exists()){
            Files.move(current.toPath(),previous.toPath(),StandardCopyOption.REPLACE_EXISTING);
        }
        try(FileOutputStream out=new FileOutputStream(current,true)){out.write(bytes);out.flush();}
        return line;
    }
    synchronized void exportTo(OutputStream out)throws IOException{
        out.write(("Android GSM Gateway diagnostic history (UTC)\nBounded rotating history; older entries may have been discarded.\n\n").getBytes(StandardCharsets.UTF_8));
        for(File f:new File[]{previous,current})if(f.isFile())try(InputStream in=new FileInputStream(f)){
            byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
        }
        out.flush();
    }
    synchronized void clear()throws IOException{
        Files.deleteIfExists(previous.toPath());Files.deleteIfExists(current.toPath());
    }
}
