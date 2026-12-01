package org.persisca.gsmgateway;

import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import java.util.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

final class AndroidContacts {
    private static final class Row{String name,photoUri;final List<String> numbers=new ArrayList<>();}
    static boolean allowed(Context c){return c.checkSelfPermission(android.Manifest.permission.READ_CONTACTS)==PackageManager.PERMISSION_GRANTED;}
    static List<ContactTransfer.Contact> read(Context c)throws Exception{return read(c,false);}
    static List<ContactTransfer.Contact> read(Context c,boolean photos)throws Exception{
        if(!allowed(c))throw new SecurityException("Contacts permission required");
        Map<String,Row> rows=new LinkedHashMap<>();
        String[] cols={Phone.LOOKUP_KEY,Phone.CONTACT_ID,Phone.DISPLAY_NAME_PRIMARY,Phone.NUMBER,Phone.PHOTO_THUMBNAIL_URI};
        try(Cursor cursor=c.getContentResolver().query(Phone.CONTENT_URI,cols,null,null,Phone.CONTACT_ID+" ASC")){
            if(cursor==null)throw new java.io.IOException("Contacts provider unavailable");
            while(cursor.moveToNext()){
                String key=cursor.getString(0);if(key==null||key.isEmpty())key="id:"+cursor.getLong(1);
                Row row=rows.get(key);if(row==null){if(rows.size()>=PrivatePhonebook.MAX_CONTACTS)throw new IllegalStateException("Too many contacts");row=new Row();row.name=cursor.getString(2);row.photoUri=cursor.getString(4);rows.put(key,row);}
                String number=cursor.getString(3);if(number!=null)row.numbers.add(number);
                if(row.numbers.size()>200)throw new IllegalStateException("Too many phone fields");
            }
        }
        List<ContactTransfer.Contact> out=new ArrayList<>();
        int photoBytes=0;
        for(Map.Entry<String,Row> e:rows.entrySet()){
            String source="android:"+Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(e.getKey().getBytes(StandardCharsets.UTF_8)));
            Row r=e.getValue();String photo="";
            if(photos&&photoBytes<2_000_000){photo=thumbnail(c,r.photoUri);if(photoBytes+photo.length()>2_000_000)photo="";photoBytes+=photo.length();}
            out.add(new ContactTransfer.Contact(r.name,r.numbers,source,photo));
        }return out;
    }
    private static String thumbnail(Context c,String raw){
        if(raw==null||raw.isEmpty())return "";
        android.net.Uri uri=android.net.Uri.parse(raw);
        if(!"content".equals(uri.getScheme())||!android.provider.ContactsContract.AUTHORITY.equals(uri.getAuthority()))return "";
        try{
            android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();bounds.inJustDecodeBounds=true;
            try(java.io.InputStream in=c.getContentResolver().openInputStream(uri)){if(in==null)return "";android.graphics.BitmapFactory.decodeStream(in,null,bounds);}
            if(bounds.outWidth<=0||bounds.outHeight<=0||bounds.outWidth>8192||bounds.outHeight>8192)return "";
            android.graphics.BitmapFactory.Options opt=new android.graphics.BitmapFactory.Options();opt.inSampleSize=1;
            while(Math.max(bounds.outWidth,bounds.outHeight)/opt.inSampleSize>256)opt.inSampleSize*=2;
            android.graphics.Bitmap b;
            try(java.io.InputStream in=c.getContentResolver().openInputStream(uri)){if(in==null)return "";b=android.graphics.BitmapFactory.decodeStream(in,null,opt);}
            if(b==null)return "";
            android.graphics.Bitmap thumb=null;
            try{
                thumb=android.media.ThumbnailUtils.extractThumbnail(b,96,96);
                for(int quality:new int[]{80,60,40}){
                    java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();if(thumb.compress(android.graphics.Bitmap.CompressFormat.JPEG,quality,out)&&out.size()<=8000)return Base64.getEncoder().encodeToString(out.toByteArray());
                }
            }finally{if(thumb!=null&&thumb!=b)thumb.recycle();b.recycle();}
        }catch(Exception ignored){}
        return "";
    }
}
