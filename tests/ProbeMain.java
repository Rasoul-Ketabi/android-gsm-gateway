import org.persisca.gsmgateway.PalProbe;
import java.net.*;import java.io.*;
public class ProbeMain {
 public static void main(String[] a) throws Exception {
  try(InputStream in=new FileInputStream(a[0])) {
   PalProbe p=new PalProbe(new InetSocketAddress("127.0.0.1",Integer.parseInt(a[1])),PalProbe.tls(in,"test-cert-pass".toCharArray()),"1001","test-long-password",System.out::println);
   p.start(); Runtime.getRuntime().addShutdownHook(new Thread(()->{try{p.stop(1000);}catch(Exception e){}}));
  }
 }
}
