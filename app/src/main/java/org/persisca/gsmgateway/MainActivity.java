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
    private EditText ip,port,user,pass,p12pass,ssid,lpcPort,hostname;
    private TextView cert,logs;
    private Button start,stop;
    private Uri p12; private PalProbe probe; private LpcServer lpc; private boolean starting, destroyed;
    private final java.util.concurrent.ExecutorService io = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final ArrayDeque<String> lines = new ArrayDeque<>();
    @Override public void onCreate(Bundle b) {
        super.onCreate(b); getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ScrollView scroll = new ScrollView(this); LinearLayout root = new LinearLayout(this); root.setOrientation(1); root.setPadding(24,48,24,32); scroll.addView(root); setContentView(scroll);
        TextView title=new TextView(this); title.setText("GSM Gateway Lab / 0.4.0\nPAL + LPC + WebRTC audio lab"); title.setTextSize(22); root.addView(title);
        ip=field(root,"Private LAN IPv4",localIp(),InputType.TYPE_CLASS_TEXT); port=field(root,"WSS port","8443",InputType.TYPE_CLASS_NUMBER);
        hostname=field(root,"Optional stable LAN DNS hostname (see README)","",InputType.TYPE_CLASS_TEXT);
        ssid=field(root,"Exact iPhone Wi-Fi SSID (case sensitive)","",InputType.TYPE_CLASS_TEXT);
        Button detect=new Button(this);detect.setText("Detect connected Wi-Fi name");root.addView(detect);detect.setOnClickListener(v->detectSsid());
        lpcPort=field(root,"LPC TLS port","3000",InputType.TYPE_CLASS_NUMBER);
        user=field(root,"Test extension","1001",InputType.TYPE_CLASS_TEXT);
        byte[] random = new byte[16]; new SecureRandom().nextBytes(random); StringBuilder s=new StringBuilder(); for(byte x:random)s.append(String.format(Locale.ROOT,"%02x",x & 255));
        pass=field(root,"Test account password",s.toString(),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        Button pick=new Button(this); pick.setText("Select local TLS PKCS#12 file"); root.addView(pick);
        cert=new TextView(this); cert.setText("No TLS identity selected"); root.addView(cert);
        pick.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,10);});
        p12pass=field(root,"PKCS#12 password","",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        start=new Button(this);start.setText("Start PAL + LPC");root.addView(start);start.setOnClickListener(v->startProbe());
        stop=new Button(this);stop.setText("Stop");stop.setEnabled(false);root.addView(stop);stop.setOnClickListener(v->stopProbe());
        Button msg=new Button(this);msg.setText("Send TEST message notification");root.addView(msg);msg.setOnClickListener(v->testPush(false));
        Button call=new Button(this);call.setText("Send TEST call ring (no audio)");root.addView(call);call.setOnClickListener(v->new android.app.AlertDialog.Builder(this).setMessage("This sends a lab call notification to your paired iPhone. No real call or audio.").setNegativeButton("Cancel",null).setPositiveButton("Send",(d,w)->testPush(true)).show());
        Button answer=new Button(this);answer.setText("ANSWER AUDIO CALL");root.addView(answer);answer.setOnClickListener(v->audioAction(true));
        Button dial=new Button(this);dial.setText("CALL REGISTERED IPHONE (audio)");root.addView(dial);dial.setOnClickListener(v->audioAction(false));
        Button end=new Button(this);end.setText("END / REJECT AUDIO CALL");root.addView(end);end.setOnClickListener(v->{PalProbe p=probe;if(p!=null)io.execute(()->{try{if(!p.hangupAudio())addLog("No active audio call");}catch(Exception e){addLog("Hangup failed");}});});
        logs=new TextView(this);logs.setTextIsSelectable(true);root.addView(logs);
        addLog("Keep Android app open. Audio lab only; microphone used on explicit answer/dial. No GSM/SMS.");
    }
    private EditText field(LinearLayout r,String name,String value,int type){ TextView l=new TextView(this);l.setText(name);r.addView(l);EditText e=new EditText(this);e.setSingleLine(true);e.setInputType(type);e.setText(value);r.addView(e);return e; }
    private void detectSsid(){
        if(checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,android.Manifest.permission.ACCESS_COARSE_LOCATION},24);return;
        }
        try{android.net.wifi.WifiManager wm=(android.net.wifi.WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
            String s=wm.getConnectionInfo().getSSID();
            if(s==null||s.equals("<unknown ssid>")||s.isEmpty()){addLog("SSID unavailable: enable location or enter Wi-Fi name manually");return;}
            if(s.length()>=2&&s.startsWith("\"")&&s.endsWith("\""))s=s.substring(1,s.length()-1);
            ssid.setText(s);addLog("Connected Wi-Fi name detected; verify iPhone uses the same network");
        }catch(Exception e){addLog("SSID detection unavailable; enter manually");}
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==24&&checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)==android.content.pm.PackageManager.PERMISSION_GRANTED)detectSsid();}
    private String localIp(){try{for(NetworkInterface n:Collections.list(NetworkInterface.getNetworkInterfaces()))for(InetAddress a:Collections.list(n.getInetAddresses()))if(a instanceof Inet4Address && a.isSiteLocalAddress() && !a.isLoopbackAddress())return a.getHostAddress();}catch(Exception ignored){}return "";}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==10 && result==RESULT_OK && data!=null){p12=data.getData();cert.setText("TLS identity selected");}}
    private void addLog(String text){runOnUiThread(()->{if(destroyed)return;lines.addLast(text);while(lines.size()>120)lines.removeFirst();logs.setText(String.join("\n",lines));});}
    private void startProbe(){
        if(starting||probe!=null)return;if(p12==null){addLog("Select a TLS identity first");return;}
        String host=ip.getText().toString().trim(), ps=port.getText().toString(), u=user.getText().toString(),pw=pass.getText().toString();char[] key=p12pass.getText().toString().toCharArray(); Uri uri=p12; String wifi=ssid.getText().toString().trim(); String lp=lpcPort.getText().toString(); String dns=hostname.getText().toString().trim().toLowerCase(Locale.ROOT);
        starting=true;start.setEnabled(false);
        io.execute(()->{
            String stage="LAN IPv4 validation"; LpcServer local=null;
            try {
                if(!host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))throw new IllegalArgumentException("Enter a numeric IPv4 address");
                InetAddress a=InetAddress.getByName(host);
                if(!(a instanceof Inet4Address)||!a.isSiteLocalAddress())throw new IllegalArgumentException("Private LAN IPv4 required");
                // Do not rely on Android's potentially filtered NetworkInterface enumeration.
                // The OS still requires this exact private address to be assigned for bind.
                stage="Port validation";
                int p=Integer.parseInt(ps.trim());
                if(p<1024||p>65535)throw new IllegalArgumentException("Port must be 1024-65535");
                stage="Account validation";
                if(!u.matches("[A-Za-z0-9._-]{1,64}")||pw.length()<12)throw new IllegalArgumentException("Nonempty user and 12+ character account password required");
                stage="Opening PKCS#12";
                PalProbe.Identity identity;
                try(InputStream in=getContentResolver().openInputStream(uri)){
                    if(in==null)throw new java.io.IOException("No certificate stream");
                    stage="Loading PKCS#12 / TLS";
                    identity=PalProbe.identity(in,key);
                }
                addLog("TLS identity loaded successfully");
                stage="LPC port validation";
                int lport=Integer.parseInt(lp.trim()); if(lport<1024||lport>65535||lport==p)throw new IllegalArgumentException("Invalid LPC port");
                stage="Wi-Fi SSID validation";if(wifi.isEmpty()||wifi.contains(","))throw new IllegalArgumentException("Invalid SSID");
                stage="LAN hostname validation";if(!dns.isEmpty()&&!dns.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*\\.home\\.arpa"))throw new IllegalArgumentException("Use a local DNS name under home.arpa");
                stage="Creating LPC listener";
                local=new LpcServer(a,lport,identity.tls,this::addLog); LpcServer readyLpc=local;
                stage="Creating WSS listener";
                PalProbe ready=new PalProbe(new InetSocketAddress(a,p),identity.tls,u,pw,wifi,identity.spki,readyLpc,this::addLog);
                ready.setAdvertisedHost(dns);
                ready.configureMedia(()->new RtcLab(getApplicationContext(),this::addLog));
                addLog("Binding private IPv4 "+a.getHostAddress()+":"+p);
                runOnUiThread(()->{
                    starting=false;if(destroyed){readyLpc.close();ready.shutdownMedia();return;}
                    try{lpc=readyLpc;probe=ready;readyLpc.start();ready.start();stop.setEnabled(true);}
                    catch(RuntimeException e){probe=null;lpc=null;readyLpc.close();ready.shutdownMedia();addLog("WSS thread start failed: "+e.getClass().getSimpleName());start.setEnabled(true);}
                });
            }catch(Exception e){
                if(local!=null)local.close();
                addLog("Start failed at "+stage+": "+e.getClass().getSimpleName());
                if(stage.equals("LAN IPv4 validation"))addLog("Check current Wi-Fi IPv4 (192.168.x.x, 10.x.x.x or 172.16-31.x.x).");
                if(stage.equals("Port validation"))addLog("Use port 1024-65535, e.g. 8443.");
                if(stage.equals("Account validation"))addLog("Use a nonempty extension and account password of at least 12 characters.");
                if(stage.contains("PKCS#12"))addLog("Select the .p12 file (not .cer) and enter its own password.");
                if(stage.equals("Wi-Fi SSID validation"))addLog("Enter the exact nonempty iPhone Wi-Fi SSID (no comma).");
                if(stage.equals("LPC port validation"))addLog("Use a port 1024-65535 different from WSS, e.g. 3000.");
                if(stage.equals("LAN hostname validation"))addLog("Leave hostname empty or configure local DNS, e.g. gsm-gateway.home.arpa.");
                if(stage.equals("Creating WSS listener"))addLog("WSS initialization rejected; report this stage.");
                runOnUiThread(()->{starting=false;if(!destroyed)start.setEnabled(true);});
            }finally{Arrays.fill(key,'\0');}
        });
    }
    private void audioAction(boolean answer){
        PalProbe p=probe;if(p==null){addLog("Start server first");return;}
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},25);addLog("Grant microphone permission, then tap audio button again");return;
        }
        io.execute(()->{try{boolean ok=answer?p.answerAudio():p.dialAudio();if(!ok)addLog(answer?"No incoming audio call to answer":"No registered iPhone or call already active");}catch(Exception e){addLog("Audio action failed: "+e.getClass().getSimpleName());}});
    }
    private void testPush(boolean call){PalProbe p=probe;if(p==null){addLog("Start PAL + LPC first");return;}io.execute(()->{try{if(!p.sendTest(call))addLog("No authorized LPC device or pending test");}catch(Exception e){addLog("Test send failed: "+e.getClass().getSimpleName());}});}
    private void stopProbe(){PalProbe old=probe;LpcServer oldLpc=lpc;probe=null;lpc=null;stop.setEnabled(false);if(old!=null)io.execute(()->{try{old.shutdownMedia();if(oldLpc!=null)oldLpc.close();old.stop(1000);}catch(Exception ignored){}runOnUiThread(()->{if(!destroyed)start.setEnabled(true);});});}
    @Override protected void onStop(){super.onStop();PalProbe p=probe;if(p!=null&&!io.isShutdown())io.execute(()->{try{p.hangupAudio();}catch(Exception ignored){}});}
    @Override protected void onDestroy(){destroyed=true;stopProbe();io.shutdown();super.onDestroy();}
}
