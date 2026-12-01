package org.persisca.gsmgateway;
import android.content.Context;
import android.net.*;
import java.net.*;
import java.util.*;

final class LanSelector {
    private static boolean usable(InetAddress a){return a instanceof Inet4Address&&a.isSiteLocalAddress()&&!a.isLoopbackAddress();}
    private static boolean lanInterface(String name){return name.matches("(?i)(wlan|swlan|ap|softap|wifi|eth|rndis|usb)[0-9._-]*");}
    static LanPolicy policy(InetAddress address)throws Exception{
        if(!usable(address))return null;
        NetworkInterface ni=NetworkInterface.getByInetAddress(address);
        if(ni==null||!ni.isUp()||!lanInterface(ni.getName()))return null;
        for(InterfaceAddress ia:ni.getInterfaceAddresses())if(address.equals(ia.getAddress()))return new LanPolicy(address.getHostAddress(),ia.getNetworkPrefixLength(),ni.getName());
        return null;
    }
    static Network wifiNetwork(Context c,InetAddress address){
        if(address==null)return null;
        ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
        if(cm!=null)for(Network n:cm.getAllNetworks()){
            NetworkCapabilities caps=cm.getNetworkCapabilities(n);LinkProperties lp=cm.getLinkProperties(n);
            if(caps==null||lp==null||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))continue;
            for(LinkAddress la:lp.getLinkAddresses())if(address.equals(la.getAddress()))return n;
        }
        return null;
    }
    static boolean isSoftAp(Context c,InetAddress address)throws Exception{
        if(address==null||wifiNetwork(c,address)!=null)return false;
        NetworkInterface ni=NetworkInterface.getByInetAddress(address);
        return ni!=null&&ni.isUp()&&ni.getName().matches("(?i)(wlan|swlan|ap|softap|wifi)[0-9._-]*");
    }
    static InetAddress choose(Context c,GatewayConfig cfg)throws Exception{
        if(!cfg.automatic){if(!cfg.ip.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))throw new IllegalArgumentException("Numeric IPv4 required");InetAddress a=InetAddress.getByName(cfg.ip);if(!usable(a))throw new IllegalArgumentException("Private LAN IPv4 required");return policy(a)==null?null:a;}
        ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
        // Prefer the active Wi-Fi Network if Android exposes multiple Wi-Fi links.
        // Never use mobile or VPN as the Gateway LAN.
        if(cm!=null){
            Network active=cm.getActiveNetwork();
            LinkedHashSet<InetAddress> wifi=new LinkedHashSet<>();
            for(Network n:cm.getAllNetworks()){
                NetworkCapabilities caps=cm.getNetworkCapabilities(n);LinkProperties lp=cm.getLinkProperties(n);
                if(caps==null||lp==null||caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))continue;
                for(LinkAddress la:lp.getLinkAddresses())if(usable(la.getAddress())){
                    if(n.equals(active))return la.getAddress();
                    wifi.add(la.getAddress());
                }
            }
            if(wifi.size()==1)return wifi.iterator().next();
            if(wifi.size()>1)return null; // ambiguous, require explicit LAN address
        }
        // Hotspot AP is not necessarily a ConnectivityManager Network on Android 11.
        // Never select cellular/VPN interfaces merely because they have a private address.
        ArrayList<InetAddress> candidates=new ArrayList<>();
        Enumeration<NetworkInterface> all=NetworkInterface.getNetworkInterfaces();if(all!=null)while(all.hasMoreElements()){
            NetworkInterface n=all.nextElement();if(!lanInterface(n.getName())||!n.isUp()||n.isLoopback())continue;
            for(InetAddress a:Collections.list(n.getInetAddresses()))if(usable(a))candidates.add(a);
        }
        if(candidates.size()==1)return candidates.get(0);
        // Ambiguous simultaneous AP/Ethernet: require explicit choice, don't bind all interfaces.
        return null;
    }
}
