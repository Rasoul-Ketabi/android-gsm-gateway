package org.persisca.gsmgateway;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** No persistent root session. Only the two fixed one-shot diagnostics can be launched. */
final class RootProbeRunner {
    private volatile Process process;
    private volatile boolean closed;
    static String quote(String s){return "'"+s.replace("'","'\"'\"'")+"'";}
    static String command(String apk,boolean gsm){
        return "PATH=/system/bin:/system/xbin; export PATH; test \"$(id -u)\" = 0 || exit 1; CLASSPATH="+quote(apk)+" exec /system/bin/app_process / org.persisca.gsmgateway.PrivilegedAudioProbe "+(gsm?"gsm":"mic");
    }
    void run(String apk,boolean gsm,Consumer<String> log){
        Process p=null;Thread reader=null;
        try{
            if(closed)return;
            p=new ProcessBuilder("su","-c",command(apk,gsm)).redirectErrorStream(true).start();process=p;
            if(closed){p.destroyForcibly();return;}
            p.getOutputStream().close();
            final Process child=p;
            reader=new Thread(()->{
                try(BufferedReader br=new BufferedReader(new InputStreamReader(child.getInputStream(),StandardCharsets.UTF_8))){
                    String line;int count=0;while((line=br.readLine())!=null){if(line.startsWith("GSM-PROBE ")&&count++<100)log.accept("Root probe: "+DiagnosticJournal.safeLine(line.substring(10)));}
                }catch(IOException ignored){}
            },"root-probe-output");reader.setDaemon(true);reader.start();
            if(!p.waitFor(40,TimeUnit.SECONDS)){log.accept("Root probe timed out (check Magisk permission)");p.destroyForcibly();}
            else{reader.join(1000);log.accept("Root probe process exit="+p.exitValue()+"; verify actual UID and sample results");}
        }catch(InterruptedException e){Thread.currentThread().interrupt();log.accept("Root probe cancelled");}
        catch(Exception e){log.accept("Root probe launch failed: "+e.getClass().getSimpleName());}
        finally{if(p!=null&&p.isAlive())p.destroyForcibly();process=null;}
    }
    void close(){closed=true;Process p=process;if(p!=null)p.destroyForcibly();}
}
