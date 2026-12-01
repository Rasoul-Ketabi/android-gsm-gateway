package org.persisca.gsmgateway;

import java.net.*;
import java.util.*;

/** Numeric, private, directly attached IPv4 subnet only. Never resolves DNS. */
final class LanPolicy {
    final String address,iface,cidr;final int prefix;
    private final long network,mask,local;
    LanPolicy(String address,int prefix,String iface){
        long n=parse(address);
        if(!privateIp(n)||prefix<8||prefix>30||!iface.matches("[A-Za-z0-9._-]{1,15}"))throw new IllegalArgumentException("Invalid LAN scope");
        this.address=address;this.prefix=prefix;this.iface=iface;local=n;mask=(0xffffffffL<<(32-prefix))&0xffffffffL;network=n&mask;cidr=format(network)+"/"+prefix;
        if(!privateIp(network)||!privateIp(network|(~mask&0xffffffffL)))throw new IllegalArgumentException("LAN scope crosses private range");
    }
    static long parse(String s){
        if(s==null||!s.matches("(0|[1-9][0-9]{0,2})(\\.(0|[1-9][0-9]{0,2})){3}"))return -1;
        long n=0;for(String p:s.split("\\.")){int i=Integer.parseInt(p);if(i>255)return -1;n=(n<<8)|i;}return n;
    }
    private static boolean privateIp(long n){return n>=0&&((n&0xff000000L)==0x0a000000L||(n&0xfff00000L)==0xac100000L||(n&0xffff0000L)==0xc0a80000L);}
    private static String format(long n){return ((n>>24)&255)+"."+((n>>16)&255)+"."+((n>>8)&255)+"."+(n&255);}
    boolean allows(String ip){long n=parse(ip);return privateIp(n)&&(n&mask)==network&&n!=network&&n!=(network|(~mask&0xffffffffL))&&n!=local;}
    boolean allows(InetAddress ip){return ip instanceof Inet4Address&&allows(ip.getHostAddress());}
    boolean allows(InetSocketAddress ip){return ip!=null&&allows(ip.getAddress());}
    /** Keep only directly attached host UDP/TCP candidates. Remove other endpoint attributes, reject unsafe connection lines. */
    String remote(String sdp){
        if(sdp==null||sdp.length()>128000)throw new IllegalArgumentException("Invalid SDP");
        StringBuilder out=new StringBuilder();int kept=0;
        for(String line:sdp.split("\\r?\\n")){
            if(line.indexOf('\r')>=0||line.indexOf('\0')>=0)throw new IllegalArgumentException("Invalid SDP");
            String lower=line.toLowerCase(Locale.ROOT);
            if(lower.startsWith("a=candidate:")){
                String[] x=line.split("\\s+");
                if(x.length<8||!allows(x[4])||!"typ".equalsIgnoreCase(x[6])||!"host".equalsIgnoreCase(x[7])||!Arrays.asList("udp","tcp").contains(x[2].toLowerCase(Locale.ROOT)))continue;
                int port;try{port=Integer.parseInt(x[5]);}catch(Exception e){continue;}if(port<1||port>65535)continue;
                boolean related=false;for(int i=8;i<x.length;i++)if("raddr".equalsIgnoreCase(x[i])||"rport".equalsIgnoreCase(x[i]))related=true;
                if(related)continue;kept++;
            }else if(lower.startsWith("c=")){
                String[] x=line.substring(2).trim().split("\\s+");
                // ICE uses c= as a default destination. Replace disallowed defaults with 0.0.0.0,
                // never resolve a hostname or give libwebrtc a public endpoint.
                if(x.length!=3||!"IN".equalsIgnoreCase(x[0]))throw new IllegalArgumentException("Invalid SDP connection");
                if(!"IP4".equalsIgnoreCase(x[1])||(!"0.0.0.0".equals(x[2])&&!allows(x[2])))line="c=IN IP4 0.0.0.0";
            }else if(lower.startsWith("a=remote-candidates:")||lower.startsWith("a=rtcp:")||lower.startsWith("a=ice-options:"))continue;
            out.append(line).append("\r\n");
        }
        if(kept==0)throw new IllegalArgumentException("No on-link ICE host candidate");return out.toString();
    }
    @Override public boolean equals(Object other){if(!(other instanceof LanPolicy))return false;LanPolicy p=(LanPolicy)other;return address.equals(p.address)&&iface.equals(p.iface)&&prefix==p.prefix;}
    @Override public int hashCode(){return Objects.hash(address,iface,prefix);}
}
