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
    private SettingsVault vault; private Spinner audioSource,audioRate; private boolean requestingMic;
    private Uri p12; private PalProbe probe; private LpcServer lpc; private boolean starting, destroyed;
    private final java.util.concurrent.ExecutorService io = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final ArrayDeque<String> lines = new ArrayDeque<>();
    private DiagnosticJournal journal;
    private final java.util.concurrent.ExecutorService exportIo=java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final int EXPORT_LOG=31;
    private boolean journalWarning;
    private CheckBox gsmPilot;private Spinner gsmAudio;private CellularController cellular;
    private final RootProbeRunner rootRunner=new RootProbeRunner();private boolean rootTesting;
    private final java.util.concurrent.ExecutorService rootIo=java.util.concurrent.Executors.newSingleThreadExecutor();
    @Override public void onCreate(Bundle b) {
        super.onCreate(b); journal=new DiagnosticJournal(getFilesDir(),512*1024);vault=new SettingsVault(this); getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ScrollView scroll = new ScrollView(this); LinearLayout root = new LinearLayout(this); root.setOrientation(1); root.setPadding(24,48,24,32); scroll.addView(root); setContentView(scroll);
        TextView title=new TextView(this); title.setText("GSM Gateway Lab / 0.5.3\nPAL + LPC + Root / ADB PCM bridge"); title.setTextSize(22); root.addView(title);
        ip=field(root,"Private LAN IPv4",vault.prefs.getString("ip",localIp()),InputType.TYPE_CLASS_TEXT); port=field(root,"WSS port",vault.prefs.getString("port","8443"),InputType.TYPE_CLASS_NUMBER);
        hostname=field(root,"Optional stable LAN DNS hostname (see README)",vault.prefs.getString("hostname",""),InputType.TYPE_CLASS_TEXT);
        ssid=field(root,"Exact iPhone Wi-Fi SSID (case sensitive)",vault.prefs.getString("ssid",""),InputType.TYPE_CLASS_TEXT);
        Button detect=new Button(this);detect.setText("Detect connected Wi-Fi name");root.addView(detect);detect.setOnClickListener(v->detectSsid());
        lpcPort=field(root,"LPC TLS port",vault.prefs.getString("lpcPort","3000"),InputType.TYPE_CLASS_NUMBER);
        user=field(root,"Test extension",vault.prefs.getString("user","1001"),InputType.TYPE_CLASS_TEXT);
        byte[] random = new byte[16]; new SecureRandom().nextBytes(random); StringBuilder s=new StringBuilder(); for(byte x:random)s.append(String.format(Locale.ROOT,"%02x",x & 255));
        pass=field(root,"Test account password",secret("accountPassword",s.toString()),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        Button pick=new Button(this); pick.setText("Select local TLS PKCS#12 file"); root.addView(pick);
        cert=new TextView(this); cert.setText("No TLS identity selected"); root.addView(cert);
        pick.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,10);});
        p12pass=field(root,"PKCS#12 password",secret("certificatePassword",""),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        String savedUri=vault.prefs.getString("certificateUri","");
        if(!savedUri.isEmpty())try{Uri saved=Uri.parse(savedUri);for(android.content.UriPermission permission:getContentResolver().getPersistedUriPermissions())if(permission.isReadPermission()&&saved.equals(permission.getUri())){p12=saved;cert.setText("Saved TLS identity selected");break;}}catch(Exception ignored){}
        Button save=new Button(this);save.setText("SAVE SETTINGS");root.addView(save);save.setOnClickListener(v->saveSettings(true));
        Button refresh=new Button(this);refresh.setText("REFRESH CURRENT LAN IP");root.addView(refresh);refresh.setOnClickListener(v->{String current=localIp();if(!current.isEmpty())ip.setText(current);});
        TextView audioLabel=new TextView(this);audioLabel.setText("Preferred microphone source (automatic rate and source fallback; restart gateway after change)");root.addView(audioLabel);
        audioSource=new Spinner(this);audioSource.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"MIC (compatibility)","VOICE_COMMUNICATION","VOICE_RECOGNITION"}));audioSource.setSelection(Math.max(0,Math.min(2,vault.prefs.getInt("audioSource",0))));root.addView(audioSource);
        TextView rateLabel=new TextView(this);rateLabel.setText("Capture sample rate (restart gateway after change)");root.addView(rateLabel);
        audioRate=new Spinner(this);audioRate.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Auto: highest compatible quality","48000 Hz","44100 Hz","32000 Hz","16000 Hz","8000 Hz"}));audioRate.setSelection(Math.max(0,Math.min(5,vault.prefs.getInt("audioRate",0))));root.addView(audioRate);
        Button mic=new Button(this);mic.setText("GRANT MICROPHONE PERMISSION");root.addView(mic);mic.setOnClickListener(v->{if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED)addLog("Microphone permission already granted");else requestMic();});
        TextView backend=new TextView(this);backend.setText("Standard Android audio (default). Optional Magisk diagnostics below; Root call bridge not yet connected.");root.addView(backend);
        Button rootMic=new Button(this);rootMic.setText("TEST MAGISK ROOT MICROPHONE");root.addView(rootMic);rootMic.setOnClickListener(v->confirmRootTest(false));
        Button rootGsm=new Button(this);rootGsm.setText("TEST MAGISK ROOT CELLULAR CAPTURE");root.addView(rootGsm);rootGsm.setOnClickListener(v->confirmRootTest(true));
        cellular=new CellularController(this,this::addLog);
        Button role=new Button(this);role.setText("REQUEST DEFAULT PHONE APP ROLE (optional)");root.addView(role);role.setOnClickListener(v->{
            if(probe!=null||starting){addLog("Stop gateway first");return;}
            android.app.role.RoleManager rm=getSystemService(android.app.role.RoleManager.class);
            if(rm==null||!rm.isRoleAvailable(android.app.role.RoleManager.ROLE_DIALER)){addLog("Default dialer role unavailable");return;}
            if(!rm.isRoleHeld(android.app.role.RoleManager.ROLE_DIALER))startActivityForResult(rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_DIALER),41);
            else addLog("Default dialer role already granted");
        });
        Button phonePerm=new Button(this);phonePerm.setText("GRANT CELLULAR CONTROL PERMISSIONS");root.addView(phonePerm);phonePerm.setOnClickListener(v->{
            if(probe!=null||starting){addLog("Stop gateway first");return;}
            java.util.ArrayList<String> permissions=new java.util.ArrayList<>();permissions.add(android.Manifest.permission.CALL_PHONE);permissions.add(android.Manifest.permission.READ_PHONE_STATE);if(android.os.Build.VERSION.SDK_INT>=33)permissions.add(android.Manifest.permission.POST_NOTIFICATIONS);
            requestPermissions(permissions.toArray(new String[0]),42);
        });
        gsmPilot=new CheckBox(this);gsmPilot.setText("Enable cellular pilot (paired iPhone may place chargeable ordinary calls)");root.addView(gsmPilot);
        TextView gsmAudioLabel=new TextView(this);gsmAudioLabel.setText("Cellular audio backend (select before Start)");root.addView(gsmAudioLabel);
        gsmAudio=new Spinner(this);gsmAudio.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Control only — handset audio","Magisk Root — experimental digital PCM","Wireless debugging — Shell PCM"}));root.addView(gsmAudio);
        Button pairAdb=new Button(this);pairAdb.setText("PAIR WIRELESS DEBUGGING");root.addView(pairAdb);pairAdb.setOnClickListener(v->{if(probe!=null||starting){addLog("Stop gateway first");return;}if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},43);addLog("Allow notifications and tap Pair again");return;}GatewayAdbPairing.prompt(this,"Open Wireless debugging > Pair device with pairing code. Enter code in this notification without closing Settings.");try{startActivity(new Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS"));}catch(Exception e){startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));}});
        Button checkAdb=new Button(this);checkAdb.setText("CHECK ADB / SHELL UID");root.addView(checkAdb);checkAdb.setOnClickListener(v->{if(probe!=null||starting){addLog("Stop gateway first");return;}io.execute(()->{try{addLog(LocalAdb.get(this).checkShell()?"ADB Shell UID 2000 verified":"ADB Shell not verified");}catch(Exception e){addLog("ADB check failed: "+e.getClass().getSimpleName());}});});
        Button disconnectAdb=new Button(this);disconnectAdb.setText("DISCONNECT ADB");root.addView(disconnectAdb);disconnectAdb.setOnClickListener(v->{if(probe!=null||starting){addLog("Stop gateway first");return;}LocalAdb.disconnectLocal();addLog("ADB disconnected; revoke paired device in Android Settings to forget authorization");});
        Button localDialer=new Button(this);localDialer.setText("OPEN LOCAL CELLULAR DIALER");root.addView(localDialer);localDialer.setOnClickListener(v->startActivity(new Intent(this,GatewayDialerActivity.class)));
        start=new Button(this);start.setText("Start PAL + LPC");root.addView(start);start.setOnClickListener(v->startProbe());
        stop=new Button(this);stop.setText("Stop");stop.setEnabled(false);root.addView(stop);stop.setOnClickListener(v->stopProbe());
        Button msg=new Button(this);msg.setText("Send TEST message notification");root.addView(msg);msg.setOnClickListener(v->testPush(false));
        Button call=new Button(this);call.setText("Send TEST call ring (no audio)");root.addView(call);call.setOnClickListener(v->new android.app.AlertDialog.Builder(this).setMessage("This sends a lab call notification to your paired iPhone. No real call or audio.").setNegativeButton("Cancel",null).setPositiveButton("Send",(d,w)->testPush(true)).show());
        Button answer=new Button(this);answer.setText("ANSWER AUDIO CALL");root.addView(answer);answer.setOnClickListener(v->audioAction(true));
        Button dial=new Button(this);dial.setText("CALL REGISTERED IPHONE (audio)");root.addView(dial);dial.setOnClickListener(v->audioAction(false));
        Button end=new Button(this);end.setText("END / REJECT AUDIO CALL");root.addView(end);end.setOnClickListener(v->{PalProbe p=probe;if(p!=null)io.execute(()->{try{if(!p.hangupAudio())addLog("No active audio call");}catch(Exception e){addLog("Hangup failed");}});});
        Button copy=new Button(this);copy.setText("COPY DIAGNOSTIC LOG");root.addView(copy);copy.setOnClickListener(v->{android.content.ClipboardManager cm=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);cm.setPrimaryClip(android.content.ClipData.newPlainText("Gateway diagnostics",logs.getText()));});
        Button export=new Button(this);export.setText("EXPORT DIAGNOSTIC LOG (.TXT)");root.addView(export);export.setOnClickListener(v->chooseLogDestination());
        Button clear=new Button(this);clear.setText("CLEAR DIAGNOSTIC HISTORY");root.addView(clear);clear.setOnClickListener(v->new android.app.AlertDialog.Builder(this).setMessage("Delete private diagnostic history? Previously exported files are not deleted.").setNegativeButton("Cancel",null).setPositiveButton("Clear",(d,w)->{try{journal.clear();lines.clear();logs.setText("");addLog("Diagnostic history cleared");}catch(java.io.IOException e){addLog("Could not clear diagnostic history");}}).show());
        logs=new TextView(this);logs.setTextIsSelectable(true);root.addView(logs);
        addLog("App session started: version 0.5.3; Android SDK "+android.os.Build.VERSION.SDK_INT+"; ABI "+android.os.Build.SUPPORTED_ABIS[0]);
        reportPreviousExit();
        if(p12==null&&!savedUri.isEmpty())addLog("Saved certificate access unavailable: select the file again");
        if(!vault.prefs.contains("accountPassword"))saveSettings(false);
        addLog("Keep gateway running. Extension 1000 = audio lab. Optional cellular pilot: select control-only, Magisk PCM or ADB Shell PCM. No SMS.");
    }
    private String secret(String name,String fallback){try{return vault.get(name,fallback);}catch(Exception e){android.util.Log.w("GsmGateway","Settings vault unavailable: "+e.getClass().getSimpleName());return "";}}
    private void saveSettings(boolean announce){
        try{
            android.content.SharedPreferences.Editor e=vault.prefs.edit();
            e.putInt("audioSource",audioSource.getSelectedItemPosition());e.putInt("audioRate",audioRate.getSelectedItemPosition());
            e.putString("ip",ip.getText().toString()).putString("port",port.getText().toString()).putString("hostname",hostname.getText().toString()).putString("ssid",ssid.getText().toString()).putString("lpcPort",lpcPort.getText().toString()).putString("user",user.getText().toString());
            vault.put(e,"accountPassword",pass.getText().toString());vault.put(e,"certificatePassword",p12pass.getText().toString());
            if(p12!=null){boolean persistent=false;for(android.content.UriPermission permission:getContentResolver().getPersistedUriPermissions())if(permission.isReadPermission()&&p12.equals(permission.getUri()))persistent=true;
                if(persistent)e.putString("certificateUri",p12.toString());else e.remove("certificateUri");}
            if(!e.commit())throw new java.io.IOException("Settings write failed");
            if(announce)addLog("Settings saved locally (passwords encrypted)");
        }catch(Exception e){addLog("Settings could not be saved securely: "+e.getClass().getSimpleName());}
    }
    private void reportPreviousExit(){
        CrashTrace t=new CrashTrace(this);String stage=t.previous();
        if(!stage.isEmpty())addLog("Previous unfinished WebRTC stage: "+stage);
        try{
            android.app.ActivityManager am=(android.app.ActivityManager)getSystemService(ACTIVITY_SERVICE);
            java.util.List<android.app.ApplicationExitInfo> exits=am.getHistoricalProcessExitReasons(getPackageName(),0,1);
            if(!exits.isEmpty()){
                android.app.ApplicationExitInfo x=exits.get(0);
                if(x.getTimestamp()>vault.prefs.getLong("reportedExit",0)){
                    addLog("Previous process exit: reason="+x.getReason()+" status="+x.getStatus());
                    vault.prefs.edit().putLong("reportedExit",x.getTimestamp()).apply();
                }
            }
        }catch(Exception ignored){}
    }
    private void requestMic(){requestingMic=true;requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},25);}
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
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==24&&checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)==android.content.pm.PackageManager.PERMISSION_GRANTED)detectSsid();if(r==25){requestingMic=false;addLog(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED?"Microphone granted; tap audio action again":"Microphone permission denied");}}
    private String localIp(){try{for(NetworkInterface n:Collections.list(NetworkInterface.getNetworkInterfaces()))for(InetAddress a:Collections.list(n.getInetAddresses()))if(a instanceof Inet4Address && a.isSiteLocalAddress() && !a.isLoopbackAddress())return a.getHostAddress();}catch(Exception ignored){}return "";}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==EXPORT_LOG){if(result==RESULT_OK&&data!=null&&data.getData()!=null)writeDiagnosticLog(data.getData());return;}if(request==10 && result==RESULT_OK && data!=null){p12=data.getData();if(p12==null)return;try{getContentResolver().takePersistableUriPermission(p12,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(SecurityException e){addLog("File provider does not allow persistent access; reselect after restart");}cert.setText("TLS identity selected");saveSettings(false);}}
    private void chooseLogDestination(){
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TITLE,"GSM-Gateway-0.5.3-"+new java.text.SimpleDateFormat("yyyyMMdd-HHmmss",Locale.ROOT).format(new Date())+".txt");
        try{startActivityForResult(i,EXPORT_LOG);}catch(android.content.ActivityNotFoundException e){addLog("No document picker installed; use Copy Diagnostic Log");}
    }
    private void writeDiagnosticLog(Uri uri){
        exportIo.execute(()->{
            try(java.io.OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                if(out==null)throw new java.io.IOException("No output stream");
                journal.exportTo(out);
                runOnUiThread(()->{if(!destroyed)Toast.makeText(this,"Diagnostic log saved",Toast.LENGTH_LONG).show();});
            }catch(Exception e){addLog("Diagnostic export failed: "+e.getClass().getSimpleName());}
        });
    }
    private void addLog(String text){
        String entry;
        try{entry=journal.append(text);}catch(Exception e){entry=DiagnosticJournal.safeLine(text);if(!journalWarning){journalWarning=true;android.util.Log.w("GsmGateway","Private diagnostic write failed");}}
        final String display=entry;
        runOnUiThread(()->{if(destroyed)return;lines.addLast(display);while(lines.size()>240)lines.removeFirst();logs.setText(String.join("\n",lines));});
    }
    private void confirmRootTest(boolean gsm){
        if(rootTesting||starting||probe!=null||!start.isEnabled()){addLog("Stop gateway and wait for shutdown before root diagnostics");return;}
        new android.app.AlertDialog.Builder(this).setTitle("Optional Magisk diagnostic")
          .setMessage(gsm?"Start an ordinary SIM call with a consenting participant first. Ask the other participant to speak. This tests capture and, only if a telephony output is declared, a brief silent output route. It stores only counts and peak levels, not audio; no voice injection or system settings changes.":"Speak briefly near the phone after granting Magisk permission. This local test measures input only; no audio file, system modification or network transmission.")
          .setNegativeButton("Cancel",null).setPositiveButton("Run test",(d,w)->{
              if(rootTesting||starting||probe!=null||!start.isEnabled())return;
              rootTesting=true;start.setEnabled(false);addLog("Starting explicit Magisk diagnostic; approve Superuser if prompted");
              final String apk=getApplicationInfo().sourceDir;
              rootIo.execute(()->{try{rootRunner.run(apk,gsm,this::addLog);}finally{runOnUiThread(()->{rootTesting=false;if(!destroyed)start.setEnabled(true);});}});
          }).show();
    }
    private void startProbe(){
        if(rootTesting||starting||probe!=null)return;if(p12==null){addLog("Select a TLS identity first");return;}
        String host=ip.getText().toString().trim(), ps=port.getText().toString(), u=user.getText().toString(),pw=pass.getText().toString();char[] key=p12pass.getText().toString().toCharArray(); Uri uri=p12; String wifi=ssid.getText().toString().trim(); String lp=lpcPort.getText().toString(); String dns=hostname.getText().toString().trim().toLowerCase(Locale.ROOT);
        final boolean gsmEnabled=gsmPilot.isChecked();final boolean rootAudio=gsmEnabled&&gsmAudio.getSelectedItemPosition()==1;final boolean shellAudio=gsmEnabled&&gsmAudio.getSelectedItemPosition()==2;
        if(gsmEnabled&&(!CellularController.roleHeld(this)||checkSelfPermission(android.Manifest.permission.CALL_PHONE)!=android.content.pm.PackageManager.PERMISSION_GRANTED||checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE)!=android.content.pm.PackageManager.PERMISSION_GRANTED)){addLog("Cellular pilot requires default phone role and cellular permissions");return;}
        final int inputSource=new int[]{android.media.MediaRecorder.AudioSource.MIC,android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION,android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION}[audioSource.getSelectedItemPosition()];
        final int inputRate=new int[]{0,48000,44100,32000,16000,8000}[audioRate.getSelectedItemPosition()];
        saveSettings(false);starting=true;start.setEnabled(false);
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
                stage="SIP grant identity";byte[] grantKey=vault.sipSecret();try{ready.configureGrantKey(grantKey);}finally{Arrays.fill(grantKey,(byte)0);}
                ready.configureMedia(()->new RtcLab(getApplicationContext(),this::addLog,inputSource,inputRate));
                if(gsmEnabled)ready.configureGsm(cellular,()->new RtcLab(getApplicationContext(),this::addLog,inputSource,inputRate,true,rootAudio,shellAudio));
                addLog("Binding private IPv4 "+a.getHostAddress()+":"+p);
                runOnUiThread(()->{
                    starting=false;if(destroyed){readyLpc.close();ready.shutdownMedia();return;}
                    try{lpc=readyLpc;probe=ready;readyLpc.start();ready.start();if(gsmEnabled){cellular.enable(ready);addLog(shellAudio?"ADB Shell PCM selected; no acoustic fallback":rootAudio?"Magisk digital PCM selected; no acoustic fallback":"Control only selected; no digital PCM");}stop.setEnabled(true);gsmPilot.setEnabled(false);gsmAudio.setEnabled(false);}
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
            requestMic();addLog("Grant microphone permission, then tap audio button again");return;
        }
        io.execute(()->{try{boolean ok=answer?p.answerAudio():p.dialAudio();if(!ok)addLog(answer?"No incoming audio call to answer":"No registered iPhone or call already active");}catch(Exception e){addLog("Audio action failed: "+e.getClass().getSimpleName());}});
    }
    private void testPush(boolean call){PalProbe p=probe;if(p==null){addLog("Start PAL + LPC first");return;}io.execute(()->{try{if(!p.sendTest(call))addLog("No authorized LPC device or pending test");}catch(Exception e){addLog("Test send failed: "+e.getClass().getSimpleName());}});}
    private void stopProbe(){if(cellular!=null)cellular.disable();if(gsmPilot!=null)gsmPilot.setEnabled(true);if(gsmAudio!=null)gsmAudio.setEnabled(true);PalProbe old=probe;LpcServer oldLpc=lpc;probe=null;lpc=null;stop.setEnabled(false);if(old!=null)io.execute(()->{try{old.shutdownMedia();if(oldLpc!=null)oldLpc.close();old.stop(1000);}catch(Exception ignored){}runOnUiThread(()->{if(!destroyed)start.setEnabled(true);});});}
    @Override protected void onStop(){super.onStop();saveSettings(false);PalProbe p=probe;if(p!=null&&!isChangingConfigurations()&&!requestingMic&&!io.isShutdown())io.execute(()->{try{p.hangupLabOnly();}catch(Exception ignored){}});}
    @Override public void onConfigurationChanged(android.content.res.Configuration config){super.onConfigurationChanged(config);addLog("Screen configuration changed; gateway retained");}
    @Override protected void onDestroy(){destroyed=true;rootRunner.close();rootIo.shutdownNow();stopProbe();io.shutdown();exportIo.shutdown();super.onDestroy();}
}
