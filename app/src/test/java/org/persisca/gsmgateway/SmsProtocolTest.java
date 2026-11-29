package org.persisca.gsmgateway;
import org.junit.Test;
import static org.junit.Assert.*;
public class SmsProtocolTest {
 @Test public void persianAndEntities(){SmsProtocol.Command c=SmsProtocol.parse("+989123456789: سلام &amp; &#x1F44B;");assertEquals("+989123456789",c.number);assertEquals("سلام & 👋",c.text);}
 @Test public void multiline(){assertEquals("first\nsecond",SmsProtocol.parse("09123456789\nfirst\nsecond").text);}
 @Test public void escapedRoundtrip(){String s="<b>سلام</b> & &#39;";assertEquals(s,SmsProtocol.unescape(SmsProtocol.escape(s)));}
 @Test(expected=IllegalArgumentException.class) public void shortNumber(){SmsProtocol.parse("112: hello");}
 @Test(expected=IllegalArgumentException.class) public void noRecipient(){SmsProtocol.parse("hello");}
 @Test(expected=IllegalArgumentException.class) public void empty(){SmsProtocol.parse("09123456789:  ");}
 @Test(expected=IllegalArgumentException.class) public void ussd(){SmsProtocol.parse("*123#: hi");}
 @Test public void idMonth(){assertEquals("12_202611",SmsProtocol.id(12,1795990000000L));}
}
