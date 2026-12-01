package org.persisca.gsmgateway;
import org.junit.Test;
import static org.junit.Assert.*;
public class LanPolicyTest{
    @Test public void actualSubnetAndNumericOnly(){
        LanPolicy p=new LanPolicy("192.168.43.1",24,"wlan0");
        assertEquals("192.168.43.0/24",p.cidr);assertTrue(p.allows("192.168.43.2"));
        for(String s:new String[]{"192.168.44.2","192.168.43.0","192.168.43.255","192.168.43.1","8.8.8.8","10.0.0.1","127.0.0.1","::1","fc00::1","host.local","192.168.043.2","192.168.43.999"})assertFalse(s,p.allows(s));
        assertEquals("172.16.0.0/16",new LanPolicy("172.16.1.1",16,"ap0").cidr);
        try{new LanPolicy("172.16.1.1",8,"ap0");fail();}catch(IllegalArgumentException expected){}
        try{new LanPolicy("192.168.1.1",24,"wlan0;id");fail();}catch(IllegalArgumentException expected){}
    }
    @Test public void stripUnsafeRemoteEndpoints(){
        LanPolicy p=new LanPolicy("192.168.43.1",24,"wlan0");
        String raw="v=0\r\nc=IN IP4 8.8.8.8\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=candidate:1 1 UDP 1 192.168.43.2 5000 typ host\r\na=candidate:2 1 UDP 1 8.8.8.8 5000 typ host\r\na=candidate:3 1 UDP 1 192.168.43.3 5000 typ relay\r\na=candidate:4 1 UDP 1 a.local 5000 typ host\r\na=rtcp:9 IN IP4 1.1.1.1\r\na=remote-candidates:1 8.8.4.4 5000\r\n";
        String s=p.remote(raw);assertTrue(s.contains("192.168.43.2"));assertTrue(s.contains("c=IN IP4 0.0.0.0"));
        for(String blocked:new String[]{"8.8.8.8","8.8.4.4","1.1.1.1","a.local","typ relay"})assertFalse(blocked,s.contains(blocked));
    }
    @Test(expected=IllegalArgumentException.class) public void onlyPublicCandidateDenied(){
        new LanPolicy("10.0.0.1",24,"ap0").remote("a=candidate:1 1 UDP 1 8.8.8.8 5000 typ host\r\n");
    }
    @Test public void localCandidateFilter(){
        String s=LanIce.forAddress("c=IN IP4 10.1.2.3\r\na=candidate:1 1 UDP 1 192.168.1.2 5000 typ host\r\na=candidate:2 1 UDP 1 10.1.2.3 5001 typ host\r\n","192.168.1.2");
        assertTrue(s.contains("192.168.1.2"));assertFalse(s.contains("10.1.2.3"));
    }
}
