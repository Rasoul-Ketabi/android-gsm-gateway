package org.persisca.gsmgateway;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import java.util.*;
import java.io.*;
import java.util.concurrent.*;
import java.security.SecureRandom;

public final class MainActivity extends Activity {
    private static final int EXPORT_LOG=31,EXPORT_CA=32;
    private static final int INK=0xff162a30,MUTED=0xff52686d,ACCENT=0xff126653,PAPER=0xfff3f6f5,LINE=0xffcbd9d5;
    private EditText ip,port,user,pass,p12pass,ssid,lpcPort,hostname;
    private TextView status,address,connection,cert,audioSummary;
    private ScrollView scroll;
    private Button toggle,generate,exportCa;
    private CheckBox autoLan,gsmPilot,smsReceive,smsSend,smsPreview;
    private Spinner audioSource,audioRate,gsmAudio;
    private LinearLayout settings,advanced,diagnostics,messaging,securityOptions;
    private TextView reliabilityStatus,securityText;
    private Uri p12;private SettingsVault vault;
    private boolean generated,destroyed,working,rootTesting,hydrating,smsReceiveConsentPending,smsSendConsentPending;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final RootProbeRunner rootRunner=new RootProbeRunner();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable refresh=new Runnable(){public void run(){if(destroyed)return;updateStatus(scroll==null||scroll.getScrollY()==0);main.postDelayed(this,1000);}};
    @Override public void onCreate(Bundle b){
        super.onCreate(b);vault=new SettingsVault(this);hydrating=true;
        scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(PAPER);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(20),dp(26),dp(20),dp(24));scroll.addView(root);setContentView(scroll);
        TextView title=label(root,"GSM Gateway",30,INK,true);title.setLetterSpacing(-0.02f);
        label(root,"LOCAL CELLULAR BRIDGE  /  0.8.5",11,MUTED,true);
        LinearLayout dashboard=panel(root);
        label(dashboard,"Gateway status",13,MUTED,true);
        status=label(dashboard,"Stopped",29,INK,true);
        address=label(dashboard,"LAN address —",15,INK,false);address.setTextIsSelectable(true);
        connection=label(dashboard,"iPhone not registered",14,MUTED,false);
        audioSummary=label(dashboard,"",13,MUTED,false);
        toggle=button(dashboard,"Start gateway",()->{if(GatewayService.running)stopGateway();else startGateway();},true);
        label(dashboard,"Runs in background until you stop it.",12,MUTED,false);
        button(dashboard,"Export diagnostic log (.txt)",()->chooseExport(EXPORT_LOG),false);
        button(dashboard,"View recent diagnostics",this::showDiagnosticSnapshot,false);
        LinearLayout reliability=section(root,"Background Reliability");
        reliabilityStatus=label(reliability,"Checking power settings…",14,INK,false);
        button(reliability,"Allow unrestricted battery use",this::batterySettings,false);
        securityOptions=section(root,"Network Security & startup options");
        securityText=label(securityOptions,"LAN policy enabled",14,INK,true);
        label(securityOptions,"Local IPv4 subnet only. Root firewall adds UID-specific egress protection; requires Magisk permission.",13,MUTED,false);
        option(securityOptions,"Keep Wi-Fi awake while running","wifiKeepAwake",true);
        option(securityOptions,"Experimental extended WebSocket timeout (90s)","extendedWssTimeout",false);
        label(securityOptions,"Default 30s. Extended timeout can retain suspended sockets longer; it does not keep iOS awake.",12,MUTED,false);
        option(securityOptions,"Automatic service recovery (when supported)","serviceRecovery",false);
        option(securityOptions,"Restart after reboot (root audio / Android 11–13; otherwise reminder)","bootStart",false);
        option(securityOptions,"Root firewall — block Internet for Gateway UID","rootFirewall",false);
        button(securityOptions,"Remove Gateway firewall rules",this::removeFirewall,false);
        label(securityOptions,"Stop Gateway before changing options. Root firewall is experimental; if interrupted, rules may remain until removed or rebooted.",12,MUTED,false);
        settings=section(root,"Connection & setup");
        autoLan=new CheckBox(this);autoLan.setText("Automatic LAN address (Wi-Fi / hotspot)");autoLan.setTextColor(INK);autoLan.setChecked(vault.prefs.getBoolean("autoLan",false));settings.addView(autoLan);
        ip=field(settings,"Manual private LAN IPv4",vault.prefs.getString("ip",localIp()),InputType.TYPE_CLASS_TEXT);
        hostname=field(settings,"Stable server hostname",vault.prefs.getString("hostname",""),InputType.TYPE_CLASS_TEXT);
        label(settings,"Create the local identity once and trust its CA on iPhone. Use the same hostname in Brekeke.",13,MUTED,false);
        ssid=field(settings,"Known iPhone Wi-Fi names (comma or newline separated)",vault.prefs.getString("ssid",""),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);ssid.setSingleLine(false);ssid.setMinLines(2);
        button(settings,"Add current Wi-Fi to known networks",this::detectSsid,false);
        generated=vault.prefs.getBoolean("generatedIdentity",false);
        String saved=vault.prefs.getString("certificateUri","");
        if(!saved.isEmpty())try{Uri u=Uri.parse(saved);for(android.content.UriPermission permission:getContentResolver().getPersistedUriPermissions())if(permission.isReadPermission()&&u.equals(permission.getUri())){p12=u;break;}}catch(Exception ignored){}
        cert=label(settings,generated?"Local hostname identity saved":p12!=null?"Imported TLS identity saved":"No TLS identity selected",13,MUTED,false);
        generate=button(settings,"Create stable local identity",()->new AlertDialog.Builder(this).setTitle("One-time iPhone setup").setMessage("Generate a local server certificate and public CA certificate. The private key remains on Android. Install and trust the CA on your iPhone and enter the new hostname in Brekeke once. Existing imported certificates remain unchanged.").setNegativeButton("Cancel",null).setPositiveButton("Create",(d,w)->generateIdentity()).show(),false);
        exportCa=button(settings,"Export iPhone CA certificate (.cer)",()->chooseExport(EXPORT_CA),false);
        button(settings,"Import existing TLS identity (.p12)",()->{if(isActive())return;startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),10);},false);
        p12pass=field(settings,"Imported certificate password",generated?"":secret("certificatePassword",""),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        port=field(settings,"WSS port",vault.prefs.getString("port","8443"),InputType.TYPE_CLASS_NUMBER);
        lpcPort=field(settings,"LPC port",vault.prefs.getString("lpcPort","3000"),InputType.TYPE_CLASS_NUMBER);
        user=field(settings,"Extension",vault.prefs.getString("user","1001"),InputType.TYPE_CLASS_TEXT);
        byte[] rnd=new byte[16];new SecureRandom().nextBytes(rnd);StringBuilder random=new StringBuilder();for(byte x:rnd)random.append(String.format(Locale.ROOT,"%02x",x&255));
        pass=field(settings,"Account password",secret("accountPassword",random.toString()),InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        button(settings,"Save connection settings",()->{if(saveSettings())toast("Settings saved");},false);
        advanced=section(root,"Cellular & audio");
        gsmPilot=new CheckBox(this);gsmPilot.setText("Enable SIM calls from paired iPhone");gsmPilot.setTextColor(INK);gsmPilot.setChecked(vault.prefs.getBoolean("gsmPilot",false));advanced.addView(gsmPilot);
        label(advanced,"Cellular audio backend",13,MUTED,true);
        gsmAudio=spinner(advanced,new String[]{"Control only — handset audio","Magisk Root — framework PCM","Magisk Root — Exynos AP (J7 Core)"},vault.prefs.getInt("gsmAudio",0));
        label(advanced,"Microphone source (extension 1000)",13,MUTED,true);
        audioSource=spinner(advanced,new String[]{"MIC (compatibility)","VOICE_COMMUNICATION","VOICE_RECOGNITION"},vault.prefs.getInt("audioSource",0));
        label(advanced,"Capture sample rate (extension 1000)",13,MUTED,true);
        audioRate=spinner(advanced,new String[]{"Auto: highest compatible quality","48000 Hz","44100 Hz","32000 Hz","16000 Hz","8000 Hz"},vault.prefs.getInt("audioRate",0));
        button(advanced,"Set default phone app",this::requestDialer,false);
        button(advanced,"Grant required permissions",this::requestRequired,false);
        button(advanced,"Open Android dialer",()->startActivity(new Intent(this,GatewayDialerActivity.class)),false);
        messaging=section(root,"Messaging (SIM SMS)");
        label(messaging,"Connect Brekeke Chat to your SIM. New messages are stored privately; existing SMS inbox is not imported.",13,MUTED,false);
        smsReceive=new CheckBox(this);smsReceive.setText("Receive SIM SMS in iPhone Chat");smsReceive.setTextColor(INK);smsReceive.setChecked(vault.prefs.getBoolean("smsReceive",false));messaging.addView(smsReceive);
        smsSend=new CheckBox(this);smsSend.setText("Allow chargeable outgoing SMS from iPhone");smsSend.setTextColor(INK);smsSend.setChecked(vault.prefs.getBoolean("smsSend",false));messaging.addView(smsSend);
        smsPreview=new CheckBox(this);smsPreview.setText("Include SMS contents in iPhone lock-screen notifications");smsPreview.setTextColor(INK);smsPreview.setChecked(vault.prefs.getBoolean("smsPreview",false));messaging.addView(smsPreview);
        label(messaging,"Enable UC in the Brekeke account. Open an individual SMS contact and type the message only. Add a new recipient here or type a phone number alone in New SMS (setup). Refresh UC after adding a new contact. Carrier charges may apply.",13,MUTED,false);
        button(messaging,"Grant SMS permissions",this::requestSms,false);
        button(messaging,"Add SMS recipient",()->{if(!smsReceive.isChecked()){toast("Enable SMS receiving first");return;}EditText input=new EditText(this);input.setInputType(InputType.TYPE_CLASS_PHONE);input.setHint("+989123456789");new AlertDialog.Builder(this).setTitle("New SMS recipient").setView(input).setNegativeButton("Cancel",null).setPositiveButton("Add",(d,w)->{String number=input.getText().toString();io.execute(()->{try{String peer=SmsStore.get(this).addRecipient(number);GatewayService.smsDirectoryChanged(peer);main.post(()->toast("Recipient added. Refresh UC contacts if needed."));}catch(Exception e){main.post(()->toast("Could not add recipient; check the number"));}});}).show();},false);
        button(messaging,"Clear private SMS history / reset chat owner",()->{if(isActive())return;new AlertDialog.Builder(this).setTitle("Delete Gateway SMS history?").setMessage("Deletes the encrypted Gateway copy and resets chat ownership. Messages in the system SMS app are unchanged. Pending carrier sends cannot be recalled.").setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->{working=true;updateStatus();io.execute(()->{try{SmsStore.get(this).clear();main.post(()->toast("Gateway SMS history cleared"));}catch(Exception e){main.post(()->toast("Could not clear SMS history"));}finally{main.post(()->{working=false;updateStatus();});}});}).show();},false);
        smsReceive.setOnCheckedChangeListener((v,checked)->{if(!hydrating&&!isActive()){if(checked){smsReceiveConsentPending=true;new AlertDialog.Builder(this).setTitle("Share new SIM SMS with paired iPhone?").setMessage("New messages, including sensitive texts and codes, will be copied into an encrypted local chat history accessible to your authenticated iPhone. No internet service is used.").setNegativeButton("Cancel",(d,w)->{smsReceiveConsentPending=false;smsReceive.setChecked(false);}).setPositiveButton("Enable",(d,w)->{smsReceiveConsentPending=false;saveSettings();requestSms();}).setOnCancelListener(d->{smsReceiveConsentPending=false;smsReceive.setChecked(false);}).show();}else{smsSend.setChecked(false);smsPreview.setChecked(false);saveSettings();}updateStatus();}});
        smsSend.setOnCheckedChangeListener((v,checked)->{if(!hydrating&&!isActive()){if(checked){if(!smsReceive.isChecked()){smsSend.setChecked(false);toast("Enable SMS receiving first");return;}smsSendConsentPending=true;new AlertDialog.Builder(this).setTitle("Allow chargeable SMS?").setMessage("Your authenticated iPhone can send real SMS from this SIM. Every message must include a destination number. The carrier may charge you.").setNegativeButton("Cancel",(d,w)->{smsSendConsentPending=false;smsSend.setChecked(false);}).setPositiveButton("Allow",(d,w)->{smsSendConsentPending=false;saveSettings();requestSms();}).setOnCancelListener(d->{smsSendConsentPending=false;smsSend.setChecked(false);}).show();}else saveSettings();}});
        smsPreview.setOnCheckedChangeListener((v,checked)->{if(!hydrating&&!isActive())saveSettings();});
        LinearLayout contacts=section(root,"Contacts & Phonebook");
        label(contacts,"Import phone contacts or a vCard file, manage private contacts and export a backup.",13,MUTED,false);
        button(contacts,"Open contact manager",()->{if(!GatewayService.running&&!GatewayService.stopping){if(isActive()||!saveSettings())return;}startActivity(new Intent(this,ContactsActivity.class));},false);
        diagnostics=section(root,"Diagnostics & lab tools");
        button(diagnostics,"Export diagnostic log (.txt)",()->chooseExport(EXPORT_LOG),false);
        button(diagnostics,"Copy recent diagnostics",()->{android.content.ClipboardManager cm=getSystemService(android.content.ClipboardManager.class);cm.setPrimaryClip(ClipData.newPlainText("Gateway diagnostics",GatewayLog.recent()));toast("Copied recent diagnostics");},false);
        button(diagnostics,"Clear diagnostic history",()->new AlertDialog.Builder(this).setMessage("Clear private diagnostic history?").setNegativeButton("Cancel",null).setPositiveButton("Clear",(d,w)->{try{GatewayLog.clear(this);updateStatus();}catch(IOException e){toast("Could not clear log");}}).show(),false);
        button(diagnostics,"Test root microphone",()->confirmRootTest(false),false);
        button(diagnostics,"Test root cellular routes",()->confirmRootTest(true),false);
        button(diagnostics,"Send test message notification",()->GatewayService.testPush(false),false);
        button(diagnostics,"Send test call notification",()->GatewayService.testPush(true),false);
        button(diagnostics,"Answer lab call",()->audioAction(0),false);
        button(diagnostics,"Call registered iPhone (1000)",()->audioAction(1),false);
        button(diagnostics,"End lab / gateway call",()->GatewayService.audioAction(2),false);
        button(diagnostics,"View recent diagnostics",this::showDiagnosticSnapshot,false);
        label(diagnostics,"Log recording continues in the background. The viewer is a stable snapshot; refresh it when needed.",12,MUTED,false);
        autoLan.setOnCheckedChangeListener((v,checked)->{if(!hydrating&&!isActive()){saveSettings();updateStatus();}});
        gsmPilot.setOnCheckedChangeListener((v,checked)->{if(!hydrating&&!isActive()){saveSettings();updateStatus();}});
        AdapterView.OnItemSelectedListener persist=new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> p,View v,int pos,long id){if(!hydrating&&!isActive()){saveSettings();updateStatus();}}public void onNothingSelected(AdapterView<?> p){}};
        gsmAudio.setOnItemSelectedListener(persist);audioSource.setOnItemSelectedListener(persist);audioRate.setOnItemSelectedListener(persist);
        hydrating=false;
        if(!vault.prefs.contains("accountPassword"))saveSettings();
        root.setFocusableInTouchMode(true);root.requestFocus();
        if(!GatewayService.running)GatewayLog.add(this,"UI opened: version 0.8.5; SDK "+Build.VERSION.SDK_INT+" ABI "+Build.SUPPORTED_ABIS[0]);
        updateStatus();
    }
    private void option(LinearLayout parent,String name,String key,boolean fallback){
        CheckBox b=new CheckBox(this);b.setText(name);b.setTextColor(INK);b.setChecked(vault.prefs.getBoolean(key,fallback));parent.addView(b);
        b.setOnCheckedChangeListener((v,checked)->{if(isActive())return;if(!vault.prefs.edit().putBoolean(key,checked).commit())toast("Option could not be saved");});
    }
    private void batterySettings(){
        try{
            if(getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())){startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));return;}
            startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,Uri.parse("package:"+getPackageName())));
        }catch(Exception e){try{startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));}catch(Exception ignored){toast("Open Android battery settings manually");}}
    }
    private void removeFirewall(){
        if(isActive())return;
        new AlertDialog.Builder(this).setTitle("Remove Gateway root firewall?").setMessage("Remove only Gateway UID firewall rules and disable this option. Requires root.").setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->{
            working=true;updateStatus();io.execute(()->{try{new RootLanFirewall().remove();vault.prefs.edit().putBoolean("rootFirewall",false).putBoolean("rootFirewallDirty",false).commit();GatewayService.securityStatus="Root firewall removed";main.post(()->{toast("Gateway firewall removed");if(!destroyed)recreate();});}catch(Exception e){main.post(()->toast("Firewall removal failed; check Magisk permission or reboot"));}finally{main.post(()->{working=false;if(!destroyed)updateStatus();});}});
        }).show();
    }
    private int dp(float n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private GradientDrawable shape(int color,int stroke,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(stroke!=0)d.setStroke(dp(1),stroke);return d;}
    private TextView label(LinearLayout parent,String text,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(text);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));t.setPadding(0,dp(5),0,dp(5));parent.addView(t);return t;}
    private LinearLayout panel(LinearLayout parent){LinearLayout p=new LinearLayout(this);p.setOrientation(1);p.setPadding(dp(16),dp(12),dp(16),dp(12));p.setBackground(shape(Color.WHITE,LINE,14));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(14),0,dp(4));parent.addView(p,lp);return p;}
    private LinearLayout section(LinearLayout root,String title){LinearLayout shell=panel(root);Button b=new Button(this);b.setAllCaps(false);b.setGravity(android.view.Gravity.CENTER_VERTICAL|android.view.Gravity.START);b.setTextSize(17);b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);b.setTextColor(INK);b.setBackgroundColor(Color.TRANSPARENT);b.setMinHeight(dp(48));b.setText(title+"  +");shell.addView(b);LinearLayout inner=new LinearLayout(this);inner.setOrientation(1);shell.addView(inner);inner.setVisibility(View.GONE);b.setOnClickListener(v->{boolean show=inner.getVisibility()!=View.VISIBLE;inner.setVisibility(show?View.VISIBLE:View.GONE);b.setText(title+(show?"  −":"  +"));});return inner;}
    private Button button(LinearLayout parent,String text,Runnable action,boolean primary){Button b=new Button(this);b.setAllCaps(false);b.setText(text);b.setTextSize(primary?17:14);b.setMinHeight(dp(48));b.setTextColor(primary?Color.WHITE:ACCENT);b.setBackground(shape(primary?ACCENT:Color.WHITE,primary?0:LINE,9));b.setPadding(dp(10),dp(6),dp(10),dp(6));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(7),0,dp(3));parent.addView(b,lp);b.setOnClickListener(v->action.run());return b;}
    private EditText field(LinearLayout r,String name,String value,int type){label(r,name,13,MUTED,true);EditText e=new EditText(this);e.setTextColor(INK);e.setTextSize(15);e.setSingleLine(true);e.setInputType(type);e.setText(value);e.setMinHeight(dp(48));r.addView(e);return e;}
    private Spinner spinner(LinearLayout r,String[] values,int selected){Spinner s=new Spinner(this);ArrayAdapter<String>a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values);a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);s.setSelection(Math.max(0,Math.min(values.length-1,selected)));s.setMinimumHeight(dp(48));r.addView(s);return s;}
    private boolean isActive(){return GatewayService.running||GatewayService.stopping||working||rootTesting;}
    private static void setTextChanged(TextView v,String text){if(!android.text.TextUtils.equals(v.getText(),text))v.setText(text);}
    private void updateStatus(){updateStatus(true);}
    private void updateStatus(boolean refreshDashboard){boolean active=GatewayService.running||GatewayService.stopping;
        if(refreshDashboard){setTextChanged(status,GatewayService.status);status.setTextColor(GatewayService.registered?ACCENT:INK);String ep=GatewayService.endpoint.isEmpty()?hostname.getText().toString().trim():GatewayService.endpoint;String a=GatewayService.address;setTextChanged(address,(ep.isEmpty()?"Server not configured":ep+":"+port.getText().toString())+"\n"+(a.isEmpty()?"LAN address —":"LAN "+a));setTextChanged(connection,(GatewayService.registered?"iPhone SIP registered":"iPhone SIP sleeping / disconnected")+"\n"+(GatewayService.lpcConnected?"iPhone LPC transport connected":"iPhone LPC not connected")+"\n"+GatewayService.lpcHealth+(smsReceive.isChecked()?(GatewayService.smsConnected?"\nSIM SMS chat connected":"\nSIM SMS chat not connected"):""));connection.setTextColor(GatewayService.registered?ACCENT:MUTED);setTextChanged(audioSummary,gsmPilot.isChecked()?String.valueOf(gsmAudio.getSelectedItem()):"SIM calls disabled");}
        setTextChanged(toggle,active?"Stop gateway":"Start gateway");toggle.setEnabled(!working&&!rootTesting&&!GatewayService.stopping);if(refreshDashboard)setTextChanged(reliabilityStatus,"Battery optimization: "+(getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())?"Exempt":"Optimized — allow unrestricted use")+"\nForeground service: "+(GatewayService.running?"Running":"Stopped")+"\nCPU wake lock: "+(GatewayService.cpuLocked?"Held":"Not held")+"\nWi-Fi lock: "+(GatewayService.wifiLocked?"Held":"Not held"));
        if(refreshDashboard)setTextChanged(securityText,GatewayService.securityStatus);enableTree(securityOptions,!isActive());enableTree(settings,!isActive());enableTree(advanced,!isActive());enableTree(messaging,!isActive());smsSend.setEnabled(!isActive()&&smsReceive.isChecked());smsPreview.setEnabled(!isActive()&&smsReceive.isChecked());ip.setEnabled(!isActive()&&!autoLan.isChecked());hostname.setEnabled(!isActive()&&!generated);p12pass.setEnabled(!isActive()&&!generated);generate.setEnabled(!isActive()&&!generated&&!LocalIdentity.p12(this).exists());exportCa.setEnabled(!working&&generated&&LocalIdentity.ca(this).exists());}
    private static void enableTree(LinearLayout root,boolean enabled){for(int i=0;i<root.getChildCount();i++){View v=root.getChildAt(i);if(v instanceof LinearLayout)enableTree((LinearLayout)v,enabled);else if((v instanceof Button||v instanceof EditText||v instanceof CheckBox||v instanceof Spinner)&&v.isEnabled()!=enabled)v.setEnabled(enabled);}}
    private void showDiagnosticSnapshot(){
        ScrollView viewer=new ScrollView(this);viewer.setFillViewport(true);
        TextView snapshot=new TextView(this);snapshot.setTextSize(12);snapshot.setTextColor(INK);snapshot.setTypeface(Typeface.MONOSPACE);snapshot.setPadding(dp(16),dp(10),dp(16),dp(10));snapshot.setTextIsSelectable(true);viewer.addView(snapshot);
        Runnable load=()->{String content=GatewayLog.recent();setTextChanged(snapshot,content.isEmpty()?"No recent diagnostic entries. Export the complete journal if needed.":content);};load.run();
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Recent diagnostic log").setView(viewer).setPositiveButton("Export",(d,w)->chooseExport(EXPORT_LOG)).setNegativeButton("Close",null).setNeutralButton("Refresh",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->load.run()));dialog.show();
    }
    private String secret(String name,String fallback){try{return vault.get(name,fallback);}catch(Exception e){return "";}}
    private boolean saveSettings(){if(hydrating||GatewayService.running||GatewayService.stopping)return false;try{var e=vault.prefs.edit().putBoolean("autoLan",autoLan.isChecked()).putBoolean("gsmPilot",gsmPilot.isChecked()).putBoolean("smsReceive",smsReceive.isChecked()&&!smsReceiveConsentPending).putBoolean("smsSend",smsReceive.isChecked()&&smsSend.isChecked()&&!smsReceiveConsentPending&&!smsSendConsentPending).putBoolean("smsPreview",smsReceive.isChecked()&&smsPreview.isChecked()&&!smsReceiveConsentPending).putInt("gsmAudio",gsmAudio.getSelectedItemPosition()).putInt("audioSource",audioSource.getSelectedItemPosition()).putInt("audioRate",audioRate.getSelectedItemPosition());e.putString("ip",ip.getText().toString()).putString("port",port.getText().toString()).putString("hostname",hostname.getText().toString().trim().toLowerCase(Locale.ROOT)).putString("ssid",ssid.getText().toString()).putString("lpcPort",lpcPort.getText().toString()).putString("user",user.getText().toString()).putBoolean("generatedIdentity",generated);vault.put(e,"accountPassword",pass.getText().toString());if(!generated){vault.put(e,"certificatePassword",p12pass.getText().toString());if(p12!=null)e.putString("certificateUri",p12.toString());}if(!e.commit())throw new IOException("settings write");return true;}catch(Exception e){GatewayLog.add(this,"Settings save failed: "+e.getClass().getSimpleName());toast("Settings could not be saved securely");return false;}}
    private void generateIdentity(){if(isActive()||generated)return;if(!saveSettings())return;working=true;updateStatus();io.execute(()->{try{LocalIdentity.generate(this,vault);main.post(()->{if(destroyed)return;generated=true;hydrating=true;hostname.setText(vault.prefs.getString("hostname",""));autoLan.setChecked(true);p12pass.setText("");cert.setText("Local hostname identity saved");hydrating=false;GatewayLog.add(this,"Stable local TLS identity generated");toast("Export the CA certificate, then trust it on iPhone");});}catch(Exception e){GatewayLog.add(this,"TLS generation failed: "+e.getClass().getSimpleName());main.post(()->toast("Could not create local identity"));}finally{main.post(()->{working=false;if(!destroyed)updateStatus();});}});}
    private void chooseExport(int kind){Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(kind==EXPORT_CA?"application/x-x509-ca-cert":"text/plain").putExtra(Intent.EXTRA_TITLE,kind==EXPORT_CA?"GSM-Gateway-CA.cer":"GSM-Gateway-0.8.5-"+new java.text.SimpleDateFormat("yyyyMMdd-HHmmss",Locale.ROOT).format(new Date())+".txt");try{startActivityForResult(i,kind);}catch(Exception e){toast("Document picker unavailable");}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;Uri uri=data.getData();if(request==10&&!isActive()){try{getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception e){toast("Provider does not allow persistent access; choose a local file");return;}if(generated){new AlertDialog.Builder(this).setTitle("Switch TLS identity?").setMessage("The generated certificate is kept, but the imported certificate must match the configured hostname. iPhone trust may need updating.").setNegativeButton("Cancel",null).setPositiveButton("Import",(d,w)->importIdentity(uri)).show();}else importIdentity(uri);return;}if(request==EXPORT_LOG||request==EXPORT_CA)io.execute(()->{try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException();if(request==EXPORT_LOG)GatewayLog.journal(this).exportTo(out);else try(InputStream in=new FileInputStream(LocalIdentity.ca(this))){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}main.post(()->toast("File exported"));}catch(Exception e){main.post(()->toast("Export failed"));}});}
    private void importIdentity(Uri uri){p12=uri;generated=false;hydrating=true;autoLan.setChecked(false);hostname.setText("");p12pass.setText("");hydrating=false;cert.setText("Imported TLS identity selected");saveSettings();updateStatus();}
    private void startGateway(){if(isActive())return;if(gsmPilot.isChecked()&&!CellularController.roleHeld(this)){advanced.setVisibility(View.VISIBLE);toast("Set Gateway as default phone app first");requestDialer();return;}if(!hasPermissions()){requestRequired();return;}if(!hasSmsPermissions()){requestSms();return;}if(!saveSettings())return;try{GatewayConfig.load(this);}catch(Exception e){GatewayLog.add(this,"Setup validation failed: "+e.getClass().getSimpleName());settings.setVisibility(View.VISIBLE);toast("Check account, certificate, hostname and Wi-Fi names");return;}try{working=true;toggle.setEnabled(false);startForegroundService(new Intent(this,GatewayService.class).setAction(GatewayService.START));main.postDelayed(()->{working=false;if(!destroyed)updateStatus();},1200);}catch(Exception e){working=false;toast("Could not start foreground service");updateStatus();}}
    private void stopGateway(){try{startService(new Intent(this,GatewayService.class).setAction(GatewayService.STOP));}catch(Exception e){toast("Unable to stop service");}}
    private boolean hasSmsPermissions(){return !smsReceive.isChecked()||(checkSelfPermission(android.Manifest.permission.RECEIVE_SMS)==PackageManager.PERMISSION_GRANTED&&(!smsSend.isChecked()||checkSelfPermission(android.Manifest.permission.SEND_SMS)==PackageManager.PERMISSION_GRANTED));}
    private void requestSms(){if(isActive())return;ArrayList<String> p=new ArrayList<>();if(smsReceive.isChecked())p.add(android.Manifest.permission.RECEIVE_SMS);if(smsSend.isChecked())p.add(android.Manifest.permission.SEND_SMS);if(!p.isEmpty())requestPermissions(p.toArray(new String[0]),44);else toast("Enable messaging first");}
    private boolean hasPermissions(){if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)return false;if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return false;return !gsmPilot.isChecked()||(checkSelfPermission(android.Manifest.permission.CALL_PHONE)==PackageManager.PERMISSION_GRANTED&&checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE)==PackageManager.PERMISSION_GRANTED);}
    private void requestRequired(){ArrayList<String> p=new ArrayList<>();p.add(android.Manifest.permission.RECORD_AUDIO);if(gsmPilot.isChecked()){p.add(android.Manifest.permission.CALL_PHONE);p.add(android.Manifest.permission.READ_PHONE_STATE);}if(Build.VERSION.SDK_INT>=33)p.add(android.Manifest.permission.POST_NOTIFICATIONS);requestPermissions(p.toArray(new String[0]),42);}
    private void requestDialer(){if(isActive())return;android.app.role.RoleManager r=getSystemService(android.app.role.RoleManager.class);if(r!=null&&r.isRoleAvailable(android.app.role.RoleManager.ROLE_DIALER)){if(!r.isRoleHeld(android.app.role.RoleManager.ROLE_DIALER))startActivityForResult(r.createRequestRoleIntent(android.app.role.RoleManager.ROLE_DIALER),41);else toast("Default phone role already granted");}else toast("Default phone role unavailable");}
    private void detectSsid(){if(isActive())return;if(checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,android.Manifest.permission.ACCESS_COARSE_LOCATION},24);return;}try{android.net.wifi.WifiManager wm=getApplicationContext().getSystemService(android.net.wifi.WifiManager.class);String s=wm.getConnectionInfo().getSSID();if(s==null||s.equals("<unknown ssid>")||s.isEmpty()){toast("Enter hotspot or Wi-Fi name manually");return;}if(s.startsWith("\"")&&s.endsWith("\"")&&s.length()>=2)s=s.substring(1,s.length()-1);ssid.setText(GatewayConfig.normalizeSsids(ssid.getText().toString()+","+s));saveSettings();}catch(Exception e){toast("Enter Wi-Fi name manually");}}
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==24&&checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)detectSsid();if(r==42)toast(hasPermissions()?"Permissions granted; tap Start":"Required permissions missing");if(r==44)toast(hasSmsPermissions()?"SMS permissions granted":"SMS permission denied; disable SMS or grant permission");}
    private String localIp(){try{for(java.net.NetworkInterface n:Collections.list(java.net.NetworkInterface.getNetworkInterfaces()))for(java.net.InetAddress a:Collections.list(n.getInetAddresses()))if(a instanceof java.net.Inet4Address&&a.isSiteLocalAddress()&&!a.isLoopbackAddress())return a.getHostAddress();}catch(Exception ignored){}return "";}
    private void confirmRootTest(boolean gsm){if(isActive()){toast("Stop gateway first");return;}new AlertDialog.Builder(this).setTitle("Root diagnostic").setMessage(gsm?"Use an ordinary active SIM call with a consenting participant. Test measures sample counts and a silent route only.":"This local microphone diagnostic records only aggregate sample counts.").setNegativeButton("Cancel",null).setPositiveButton("Run",(d,w)->{rootTesting=true;updateStatus();io.execute(()->{try{rootRunner.run(getApplicationInfo().sourceDir,gsm,s->GatewayLog.add(this,s));}finally{main.post(()->{rootTesting=false;if(!destroyed)updateStatus();});}});}).show();}
    private void audioAction(int action){if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestRequired();return;}GatewayService.audioAction(action);}
    private void toast(String s){if(!destroyed)Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    @Override protected void onResume(){super.onResume();main.removeCallbacks(refresh);main.post(refresh);}
    @Override protected void onStop(){super.onStop();if(!isActive())saveSettings();main.removeCallbacks(refresh);}
    @Override protected void onDestroy(){destroyed=true;main.removeCallbacks(refresh);rootRunner.close();io.shutdown();super.onDestroy();}
}
