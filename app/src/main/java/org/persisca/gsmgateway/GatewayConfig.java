package org.persisca.gsmgateway;
import android.content.Context;
import android.net.Uri;
import java.util.*;

final class GatewayConfig {
    final String ip,host,wifi,user,password,certificatePassword,certificateUri;
    final int port,lpcPort,source,rate,backend;
    final boolean automatic,cellular,generated;
    private GatewayConfig(SettingsVault v)throws Exception{
        var p=v.prefs;
        ip=p.getString("ip","").trim();host=p.getString("hostname","").trim().toLowerCase(Locale.ROOT);
        wifi=normalizeSsids(p.getString("ssid",""));user=p.getString("user","1001").trim();
        password=v.get("accountPassword","");certificatePassword=v.get("certificatePassword","");
        certificateUri=p.getString("certificateUri","");generated=p.getBoolean("generatedIdentity",false);
        automatic=p.getBoolean("autoLan",false);cellular=p.getBoolean("gsmPilot",false);
        backend=Math.max(0,Math.min(2,p.getInt("gsmAudio",0)));
        source=new int[]{1,7,6}[Math.max(0,Math.min(2,p.getInt("audioSource",0)))];
        rate=new int[]{0,48000,44100,32000,16000,8000}[Math.max(0,Math.min(5,p.getInt("audioRate",0)))];
        port=validPort(p.getString("port","8443"));lpcPort=validPort(p.getString("lpcPort","3000"));
        if(port==lpcPort||!user.matches("[A-Za-z0-9._-]{1,64}")||password.length()<12)throw new IllegalArgumentException("Account or ports invalid");
        if(!host.isEmpty()&&!validHost(host))throw new IllegalArgumentException("Invalid local hostname");
        if(automatic&&host.isEmpty())throw new IllegalArgumentException("Automatic LAN requires a stable hostname and matching TLS certificate");
        if(!generated&&certificateUri.isEmpty())throw new IllegalArgumentException("Select or generate TLS identity");
        if(wifi.isEmpty())throw new IllegalArgumentException("Enter known iPhone Wi-Fi names");
    }
    static GatewayConfig load(Context c)throws Exception{return new GatewayConfig(new SettingsVault(c));}
    static int validPort(String s){int n=Integer.parseInt(s.trim());if(n<1024||n>65535)throw new IllegalArgumentException("Port range");return n;}
    static boolean validHost(String h){return h.length()<=253&&h.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.(?:local|home\\.arpa)");}
    static String normalizeSsids(String s){
        LinkedHashSet<String> names=new LinkedHashSet<>();
        for(String raw:s.split("[,\\r\\n]+")){String name=raw.trim();if(name.isEmpty())continue;if(name.length()>32||name.indexOf('\0')>=0)throw new IllegalArgumentException("Invalid SSID");names.add(name);}
        if(names.size()>10)throw new IllegalArgumentException("Maximum ten known networks");
        return String.join(",",names);
    }
}
