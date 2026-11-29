package org.persisca.gsmgateway;
import org.junit.Test;
import static org.junit.Assert.*;
public class GsmControlTest {
 @Test public void numberSyntax(){assertTrue(GsmControl.ordinaryNumber("+989123456789"));assertTrue(GsmControl.ordinaryNumber("09123456789"));for(String x:new String[]{"1000","112","*123#","911;foo","%2b989123456789","1234567890123456","1234567\r\n"})assertFalse(x,GsmControl.ordinaryNumber(x));}
}
