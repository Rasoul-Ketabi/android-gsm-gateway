package org.persisca.gsmgateway;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import javax.net.ssl.*;

/** Separate LAN-bound HTTPS listener; accepts only capability GETs. No cleartext, upload, or file paths. */
final class AvatarHttps implements AutoCloseable{
    private final SSLServerSocket server;
    private final AvatarTickets tickets=new AvatarTickets();
    private final Set<Socket> clients=ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor workers=new ThreadPoolExecutor(4,4,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(8));
    private final String base;private volatile LanPolicy lanPolicy;
    void restrictLan(LanPolicy p){lanPolicy=p;}
    private final Consumer<String> log;
    private volatile boolean closed;
    private boolean reported;
    AvatarHttps(InetAddress address,String host,SSLContext tls,Consumer<String> logger)throws IOException{
        log=logger;
        String h=host.isEmpty()?address.getHostAddress():host;
        if(!h.matches("[A-Za-z0-9.-]+"))throw new IOException("Invalid avatar host");
        SSLServerSocket s=(SSLServerSocket)tls.getServerSocketFactory().createServerSocket();
        try{s.bind(new InetSocketAddress(address,0),12);s.setEnabledProtocols(Arrays.stream(s.getSupportedProtocols()).filter(x->x.equals("TLSv1.2")||x.equals("TLSv1.3")).toArray(String[]::new));}
        catch(Exception e){try{s.close();}catch(Exception ignored){}throw new IOException("Avatar listener unavailable",e);}
        server=s;base="https://"+h+":"+server.getLocalPort()+"/avatar/";
    }
    synchronized String url(String tenant,String peer,AvatarTickets.Image image){return closed?"":base+tickets.issue(tenant,peer,image);}
    void revoke(String tenant){tickets.revoke(tenant);}
    void start(){
        Thread accept=new Thread(()->{
            while(!closed)try{
                Socket s=server.accept();
                if(lanPolicy!=null&&!lanPolicy.allows(s.getInetAddress())){s.close();continue;}
                s.setSoTimeout(3500);clients.add(s);
                if(closed){drop(s);break;}
                try{workers.execute(()->serve(s));}catch(RejectedExecutionException e){drop(s);}
            }catch(IOException e){if(!closed)log.accept("Avatar HTTPS accept unavailable");break;}
        },"avatar-https");accept.setDaemon(true);accept.start();
    }
    private void drop(Socket s){clients.remove(s);try{s.close();}catch(IOException ignored){}}
    private void serve(Socket s){
        try{
            ((SSLSocket)s).startHandshake();
            InputStream in=new BufferedInputStream(s.getInputStream());String request=readHeaders(in);
            String token=token(request);AvatarTickets.Image image=token==null?null:tickets.get(token);
            OutputStream out=s.getOutputStream();
            if(image==null){out.write(("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n").getBytes(StandardCharsets.US_ASCII));}
            else{
                String header="HTTP/1.1 200 OK\r\nContent-Type: "+image.type+"\r\nContent-Length: "+image.bytes.length+"\r\nConnection: close\r\nCache-Control: private, no-store\r\nX-Content-Type-Options: nosniff\r\n\r\n";
                out.write(header.getBytes(StandardCharsets.US_ASCII));out.write(image.bytes);
                synchronized(this){if(!reported){reported=true;log.accept("Avatar HTTPS image served");}}
            }out.flush();
        }catch(Exception ignored){}finally{drop(s);}
    }
    private static String readHeaders(InputStream in)throws IOException{
        ByteArrayOutputStream data=new ByteArrayOutputStream();int end=0;
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(data.size()<8192&&System.nanoTime()<deadline){
            int b=in.read();if(b<0)break;data.write(b);
            end=(end<<8)|b;if(end==0x0d0a0d0a)return data.toString("US-ASCII");
        }throw new IOException("Incomplete HTTP headers");
    }
    static String token(String headers){
        int i=headers.indexOf("\r\n");if(i<0)return null;
        String line=headers.substring(0,i);if(!line.matches("GET /avatar/[A-Za-z0-9_-]{32} HTTP/1\\.[01]"))return null;
        return line.substring(12,44);
    }
    @Override public synchronized void close(){closed=true;tickets.clear();try{server.close();}catch(IOException ignored){}for(Socket s:clients)drop(s);workers.shutdownNow();}
}
