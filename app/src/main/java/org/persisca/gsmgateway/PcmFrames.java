package org.persisca.gsmgateway;

final class PcmFrames {
    static final int RATE=48000, SAMPLES=480, BYTES=960;
    private PcmFrames(){}
    // Exactly 10 ms in each frame. Retain the native rate when it is already 48 kHz.
    static void convert(short[] in,short[] out){
        if(in.length==out.length){System.arraycopy(in,0,out,0,in.length);return;}
        if(in.length>out.length){
            // Weighted box low-pass before decimation. No forced narrowband conversion.
            for(int i=0;i<out.length;i++){
                double a=(double)i*in.length/out.length,b=(double)(i+1)*in.length/out.length,sum=0;
                for(int j=(int)a;j<Math.ceil(b)&&j<in.length;j++)sum+=in[j]*(Math.min(b,j+1)-Math.max(a,j));
                out[i]=(short)Math.round(sum/(b-a));
            }
        }else for(int i=0;i<out.length;i++){
            double x=(double)i*in.length/out.length;int j=(int)x,k=Math.min(j+1,in.length-1);
            out[i]=(short)Math.round(in[j]+(in[k]-in[j])*(x-j));
        }
    }
    static void encode(short[] in,byte[] out){for(int i=0;i<in.length;i++){out[i*2]=(byte)in[i];out[i*2+1]=(byte)(in[i]>>8);}}
    static void decode(byte[] in,short[] out){for(int i=0;i<out.length;i++)out[i]=(short)((in[i*2]&255)|(in[i*2+1]<<8));}
    static int peak(short[] in){int peak=0;for(short v:in)peak=Math.max(peak,Math.abs((int)v));return peak;}
}
