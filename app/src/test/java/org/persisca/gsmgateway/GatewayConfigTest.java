package org.persisca.gsmgateway;
import org.junit.Test;
import static org.junit.Assert.*;
public class GatewayConfigTest {
 @Test public void stableHosts(){assertTrue(GatewayConfig.validHost("gsm-123.local"));assertTrue(GatewayConfig.validHost("gsm-gateway.home.arpa"));assertFalse(GatewayConfig.validHost("example.com"));assertFalse(GatewayConfig.validHost("bad.local.evil.com"));}
 @Test public void knownNetworks(){assertEquals("Home,Phone hotspot,Pocket WiFi",GatewayConfig.normalizeSsids("Home,\nPhone hotspot, Home, Pocket WiFi"));}
 @Test(expected=IllegalArgumentException.class) public void tooMany(){GatewayConfig.normalizeSsids("1,2,3,4,5,6,7,8,9,10,11");}
}
