package org.persisca.gsmgateway;
import org.junit.Test;
import static org.junit.Assert.*;
public class SipDiagnosticTest {
 @Test public void optionsStarAndTabbedCseq(){SipLab.Request r=new SipLab.Request("OPTIONS * SIP/2.0\r\nVia: SIP/2.0/WSS test;branch=z9hG4bK1\r\nFrom: <sip:test@host>;tag=1\r\nTo: <sip:host>\r\nCall-ID: 1\r\nCSeq: 1\tOPTIONS\r\nContent-Length: 0\r\n\r\n");assertEquals("OPTIONS",r.method);}
 @Test public void malformedReasonDoesNotContainWire(){try{new SipLab.Request("private");fail();}catch(IllegalArgumentException e){assertEquals("header-terminator",e.getMessage());}}
}
