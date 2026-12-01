package org.persisca.gsmgateway;

import android.graphics.*;
import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.util.*;
import java.util.function.Consumer;
import javax.net.ssl.SSLContext;

/** Local thumbnails or deterministic generated avatars; no network or third-party image lookup. */
final class LocalAvatars implements AvatarProvider,AutoCloseable {
    private final PrivatePhonebook book;
    private final AvatarHttps http;
    private final Consumer<String> log;
    private boolean issued;
    LocalAvatars(InetAddress address,String host,SSLContext tls,PrivatePhonebook book,Consumer<String> logger)throws Exception{this(address,host,tls,book,logger,null);}
    LocalAvatars(InetAddress address,String host,SSLContext tls,PrivatePhonebook book,Consumer<String> logger,LanPolicy policy)throws Exception{
        this.book=book;log=logger;http=new AvatarHttps(address,host,tls,logger);http.restrictLan(policy);http.start();
    }
    public String url(String tenant,String peer,String name,boolean self)throws Exception{
        String number=self?"":SmsProtocol.BUDDY.equals(peer)?"":SmsProtocol.peerAddress(SmsProtocol.internalPeer(peer));
        String photo=number.isEmpty()?"":book.photo(tenant,number);
        AvatarTickets.Image image=null;
        if(!photo.isEmpty())try{
            byte[] data=Base64.getDecoder().decode(photo);
            if(data.length>=4&&data.length<=8000&&(data[0]&255)==255&&(data[1]&255)==216&&(data[data.length-2]&255)==255&&(data[data.length-1]&255)==217)image=new AvatarTickets.Image(data,"image/jpeg");
        }catch(IllegalArgumentException ignored){}
        if(image==null)image=render(peer,number,name,self);
        String url=http.url(tenant,peer,image);
        synchronized(this){if(!issued&&!url.isEmpty()){issued=true;log.accept("UC local avatar URL advertised");}}
        return url;
    }
    public void revoke(String tenant){http.revoke(tenant);}
    public void close(){http.close();}
    private static final int[] BG={0xffdce9f9,0xffd8eee4,0xfff0e3fa,0xfffce8d7,0xffdbeef1,0xfff7e0e5};
    private static final int[] FG={0xff28578c,0xff236547,0xff70419a,0xff9a5421,0xff236a76,0xff9d3e56};
    private static AvatarTickets.Image render(String peer,String number,String name,boolean self)throws Exception{
        int color=Math.floorMod(peer.hashCode(),BG.length);
        Bitmap b=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888);
        try{
            Canvas c=new Canvas(b);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            int bg=BG[color],fg=FG[color];
            if(self){bg=0xffdbeafe;fg=0xff1d4ed8;}
            else if(number.equalsIgnoreCase("MissedCalls")){bg=0xfffee2e2;fg=0xffb91c1c;}
            else if(!number.isEmpty()&&!number.matches("\\+?[0-9]+")){bg=0xfffef3c7;fg=0xff92400e;}
            c.drawColor(bg);p.setColor(fg);
            String label=name==null?"":name.trim();
            if(self)text(c,p,"YOU",27);
            else if(SmsProtocol.BUDDY.equals(peer)){text(c,p,"+",55);}
            else if(number.equalsIgnoreCase("MissedCalls")){
                // Distinct missed-call icon, not an actual carrier presence signal.
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(6);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
                Path path=new Path();path.moveTo(20,66);path.cubicTo(32,47,64,47,76,66);c.drawPath(path,p);
                c.drawLine(20,66,33,70,p);c.drawLine(76,66,63,70,p);c.drawLine(35,22,61,44,p);c.drawLine(61,44,61,29,p);c.drawLine(61,44,46,44,p);p.setStyle(Paint.Style.FILL);
            }else if(!label.isEmpty()&&!label.equals(number)&&Character.isLetter(label.codePointAt(0))){
                String initial=new String(Character.toChars(label.codePointAt(0))).toUpperCase(Locale.ROOT);text(c,p,initial,49);
            }else if(!number.isEmpty()&&!number.matches("\\+?[0-9]+")){
                // Alphanumeric sender: a simple organization mark.
                c.drawRoundRect(23,23,73,76,5,5,p);p.setColor(bg);
                for(int x=32;x<=56;x+=12)for(int y=32;y<=56;y+=12)c.drawRect(x,y,x+6,y+6,p);
                c.drawRect(44,63,52,76,p);
            }else{
                p.setColor(0xff64748b);c.drawColor(0xfff1f5f9);
                c.drawCircle(48,34,14,p);c.drawRoundRect(22,53,74,85,18,18,p);
            }
            ByteArrayOutputStream out=new ByteArrayOutputStream();if(!b.compress(Bitmap.CompressFormat.PNG,100,out))throw new java.io.IOException("Avatar encoding");
            return new AvatarTickets.Image(out.toByteArray(),"image/png");
        }finally{b.recycle();}
    }
    private static void text(Canvas c,Paint p,String label,int size){p.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));p.setTextAlign(Paint.Align.CENTER);p.setTextSize(size);Paint.FontMetrics fm=p.getFontMetrics();c.drawText(label,48,48-(fm.ascent+fm.descent)/2,p);}
}
