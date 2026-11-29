package org.persisca.gsmgateway;
import org.junit.Test;
import static org.junit.Assert.*;
public class PcmFramesTest {
 @Test public void sameRateBitExact(){short[] a={-32768,-1,0,1,32767},b=new short[5];PcmFrames.convert(a,b);assertArrayEquals(a,b);byte[] bytes=new byte[10];PcmFrames.encode(a,bytes);PcmFrames.decode(bytes,b);assertArrayEquals(a,b);}
 @Test public void resampleConstantPreserved(){for(int r:new int[]{48000,44100,32000,16000,8000}){short[] a=new short[r/100],b=new short[480],c=new short[r/100];java.util.Arrays.fill(a,(short)1234);PcmFrames.convert(a,b);PcmFrames.convert(b,c);for(short v:c)assertEquals(1234,v);}}
 @Test public void downsampleRejectsAlternatingHighFrequency(){short[] a={1000,-1000,1000,-1000},b=new short[2];PcmFrames.convert(a,b);assertArrayEquals(new short[]{0,0},b);}
}
