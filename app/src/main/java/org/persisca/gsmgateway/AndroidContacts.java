package org.persisca.gsmgateway;

import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import java.util.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

final class AndroidContacts {
    private static final class Row{String name;final List<String> numbers=new ArrayList<>();}
    static boolean allowed(Context c){return c.checkSelfPermission(android.Manifest.permission.READ_CONTACTS)==PackageManager.PERMISSION_GRANTED;}
    static List<ContactTransfer.Contact> read(Context c)throws Exception{
        if(!allowed(c))throw new SecurityException("Contacts permission required");
        Map<String,Row> rows=new LinkedHashMap<>();
        String[] cols={Phone.LOOKUP_KEY,Phone.CONTACT_ID,Phone.DISPLAY_NAME_PRIMARY,Phone.NUMBER};
        try(Cursor cursor=c.getContentResolver().query(Phone.CONTENT_URI,cols,null,null,Phone.CONTACT_ID+" ASC")){
            if(cursor==null)throw new java.io.IOException("Contacts provider unavailable");
            while(cursor.moveToNext()){
                String key=cursor.getString(0);if(key==null||key.isEmpty())key="id:"+cursor.getLong(1);
                Row row=rows.get(key);if(row==null){if(rows.size()>=PrivatePhonebook.MAX_CONTACTS)throw new IllegalStateException("Too many contacts");row=new Row();row.name=cursor.getString(2);rows.put(key,row);}
                String number=cursor.getString(3);if(number!=null)row.numbers.add(number);
                if(row.numbers.size()>200)throw new IllegalStateException("Too many phone fields");
            }
        }
        List<ContactTransfer.Contact> out=new ArrayList<>();
        for(Map.Entry<String,Row> e:rows.entrySet()){
            String source="android:"+Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(e.getKey().getBytes(StandardCharsets.UTF_8)));
            Row r=e.getValue();out.add(new ContactTransfer.Contact(r.name,r.numbers,source));
        }return out;
    }
}
