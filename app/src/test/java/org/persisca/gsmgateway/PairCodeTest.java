package org.persisca.gsmgateway;
import org.junit.Test;
import static org.junit.Assert.*;
public class PairCodeTest {
 @Test public void normalize(){assertEquals("123456",GatewayAdbPairing.normalize("۱۲۳ ٤٥٦"));assertNull(GatewayAdbPairing.normalize("123456x"));assertNull(GatewayAdbPairing.normalize("12345"));}
}
