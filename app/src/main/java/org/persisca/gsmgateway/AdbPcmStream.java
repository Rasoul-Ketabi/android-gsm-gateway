package org.persisca.gsmgateway;
import java.io.*;
import java.util.function.Consumer;
import io.github.muntashirakon.adb.AdbStream;

/** Android shell v2 framing: stdout PCM, stderr diagnostics, stdin PCM. */
final class AdbPcmStream implements Closeable {
    private final AdbStream stream;
    private final InputStream rawIn;
    private final OutputStream rawOut;
    private final Consumer<String> log;
    private final ByteArrayOutputStream err=new ByteArrayOutputStream();
    private byte[] pending=new byte[0];private int pos;
    AdbPcmStream(AdbStream s,Consumer<String> logger){stream=s;rawIn=s.openInputStream();rawOut=s.openOutputStream();log=logger;}
    private int readByte()throws IOException{int b=rawIn.read();if(b<0)throw new EOFException();return b;}
    InputStream input(){return new InputStream(){
        @Override public int read()throws IOException{byte[] b=new byte[1];return read(b,0,1)<0?-1:b[0]&255;}
        @Override public int read(byte[] b,int off,int len)throws IOException{
            if(len==0)return 0;
            while(pos>=pending.length){
                int id=rawIn.read();if(id<0||id==3)return -1;
                long size=(long)readByte()|((long)readByte()<<8)|((long)readByte()<<16)|((long)readByte()<<24);
                if(size>1048576)throw new IOException("ADB shell frame length");
                byte[] p=new byte[(int)size];new DataInputStream(rawIn).readFully(p);
                if(id==2){for(byte x:p){if(x=='\n'){String line=err.toString("UTF-8");err.reset();if(line.startsWith("GSM-PCM "))log.accept("Shell PCM: "+DiagnosticJournal.safeLine(line.substring(8)));}else if(err.size()<2048)err.write(x);}continue;}
                if(id!=1)continue;pending=p;pos=0;
            }
            int n=Math.min(len,pending.length-pos);System.arraycopy(pending,pos,b,off,n);pos+=n;return n;
        }
    };}
    OutputStream output(){return new OutputStream(){
        @Override public void write(int v)throws IOException{write(new byte[]{(byte)v});}
        @Override public void write(byte[] b,int off,int len)throws IOException{if(len==0)return;byte[] frame=new byte[5+len];frame[0]=0;for(int i=0;i<4;i++)frame[1+i]=(byte)(len>>(8*i));System.arraycopy(b,off,frame,5,len);rawOut.write(frame);rawOut.flush();}
    };}
    @Override public void close()throws IOException{stream.close();}
}
