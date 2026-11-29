package org.persisca.gsmgateway;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.*;
import java.io.InputStream;
import java.net.*;
import java.util.*;
import java.security.SecureRandom;

public final class MainActivity extends Activity {
    private EditText ip,port,user,pass,p12pass;
    private TextView cert,logs;
    private Button start,stop;
    private Uri p12; private PalProbe probe; private boolean starting, destroyed;
    private final java.util.concurrent.ExecutorService io = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final ArrayDeque<String> lines = new ArrayDeque<>();
    @Override public void onCreate(Bundle b) {
        super.onCreate(b); getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ScrollView scroll = new ScrollView(this); LinearLayout root = new LinearLayout(this); root.setOrientation(1); root.setPadding(24,48,24,32); scroll.addView(root); setContentView(scroll);
        TextView title=new TextView(this); title.setText("GSM Gateway Lab / 0.1.0\nBrekeke PAL transport probe only"); title.setTextSize(22); root.addView(title);
        ip=field(root,"Private LAN IPv4",localIp(),InputType.TYPE_CLASS_TEXT); port=field(root,"WSS port","8443",InputType.TYPE_CLASS_NUMBER);
        user=field(root,"Test extension","1001",InputType.TYPE_CLASS_TEXT);
        byte[] random = new byte[16]; new SecureRandom().nextBytes(random); StringBuilder s=new StringBuilder(); for(byte x:random)s.append(String.format(Locale.ROOT,"%02x",x & 255));
        pass=field(root,"Test account password",s.toString(),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        Button pick=new Button(this); pick.setText("Select local TLS PKCS#12 file"); root.addView(pick);
        cert=new TextView(this); cert.setText("No TLS identity selected"); root.addView(cert);
        pick.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,10);});
        p12pass=field(root,"PKCS#12 password","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        start=new Button(this);start.setText("Start WSS probe");root.addView(start);start.setOnClickListener(v->startProbe());
        stop=new Button(this);stop.setText("Stop");stop.setEnabled(false);root.addView(stop);stop.setOnClickListener(v->stopProbe());
        logs=new TextView(this);logs.setTextIsSelectable(true);root.addView(logs);
        addLog("Keep Android app open. No SMS/call permissions, no external service.");
    }
    private EditText field(LinearLayout r,String name,String value,int type){ TextView l=new TextView(this);l.setText(name);r.addView(l);EditText e=new EditText(this);e.setSingleLine(true);e.setInputType(type);e.setText(value);r.addView(e);return e; }
    private String localIp(){try{for(NetworkInterface n:Collections.list(NetworkInterface.getNetworkInterfaces()))for(InetAddress a:Collections.list(n.getInetAddresses()))if(a instanceof Inet4Address && a.isSiteLocalAddress() && !a.isLoopbackAddress())return a.getHostAddress();}catch(Exception ignored){}return "";}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==10 && result==RESULT_OK && data!=null){p12=data.getData();cert.setText("TLS identity selected");}}
    private void addLog(String text){runOnUiThread(()->{if(destroyed)return;lines.addLast(text);while(lines.size()>120)lines.removeFirst();logs.setText(String.join("\n",lines));});}
    private void startProbe(){
        if(starting||probe!=null)return;if(p12==null){addLog("Select a TLS identity first");return;}
        String host=ip.getText().toString().trim(), ps=port.getText().toString(), u=user.getText().toString(),pw=pass.getText().toString();char[] key=p12pass.getText().toString().toCharArray(); Uri uri=p12;
        starting=true;start.setEnabled(false);
        io.execute(()->{PalProbe candidate=null;try{
            if(!host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))throw new IllegalArgumentException();
            InetAddress a=InetAddress.getByName(host);if(!a.isSiteLocalAddress()||NetworkInterface.getByInetAddress(a)==null)throw new IllegalArgumentException();
            int p=Integer.parseInt(ps);if(p<1024||p>65535)throw new IllegalArgumentException();
            try(InputStream in=getContentResolver().openInputStream(uri)){candidate=new PalProbe(new InetSocketAddress(a,p),PalProbe.tls(in,key),u,pw,this::addLog);}
            PalProbe ready=candidate;runOnUiThread(()->{starting=false;if(destroyed)return;probe=ready;ready.start();stop.setEnabled(true);});
        }catch(Exception e){addLog("Start failed: "+e.getClass().getSimpleName());runOnUiThread(()->{starting=false;if(!destroyed)start.setEnabled(true);});}finally{Arrays.fill(key,'\0');}});
    }
    private void stopProbe(){PalProbe old=probe;probe=null;stop.setEnabled(false);if(old!=null)io.execute(()->{try{old.stop(1000);}catch(Exception ignored){}runOnUiThread(()->{if(!destroyed)start.setEnabled(true);});});}
    @Override protected void onDestroy(){destroyed=true;stopProbe();io.shutdown();super.onDestroy();}
}
