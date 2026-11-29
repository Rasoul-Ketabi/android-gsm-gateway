package org.persisca.gsmgateway;
import android.content.Context;
import java.io.*;
import java.util.*;
final class GatewayLog {
    private static DiagnosticJournal journal;
    private static final ArrayDeque<String> recent=new ArrayDeque<>();
    static synchronized DiagnosticJournal journal(Context c){if(journal==null)journal=new DiagnosticJournal(c.getFilesDir(),512*1024);return journal;}
    static synchronized void add(Context c,String s){String line;try{line=journal(c).append(s);}catch(Exception e){line=DiagnosticJournal.safeLine(s);}recent.add(line);while(recent.size()>240)recent.removeFirst();}
    static synchronized String recent(){return String.join("\n",recent);}
    static synchronized void clear(Context c)throws IOException{journal(c).clear();recent.clear();}
}
