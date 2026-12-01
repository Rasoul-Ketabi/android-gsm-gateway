package org.persisca.gsmgateway;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.net.Uri;
import android.os.Build;
import android.security.keystore.*;
import android.telephony.*;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** App-private, encrypted SMS spool. No READ_SMS, no system inbox import, no network on its own. */
final class SmsStore extends SQLiteOpenHelper implements SmsChat {
    private static final String ALIAS="gsm-gateway-sms-v1";
    private static final int MAX_ROWS=2000;
    private static SmsStore instance;
    private final Context context;
    private final SettingsVault vault;
    private final SecureRandom rng=new SecureRandom();
    private SecretKey key;
    static synchronized SmsStore get(Context c){if(instance==null)instance=new SmsStore(c.getApplicationContext());return instance;}
    private SmsStore(Context c){super(c,"gateway-sms.db",null,3);context=c;vault=new SettingsVault(c);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE meta (k TEXT PRIMARY KEY, v TEXT NOT NULL)");
        d.execSQL("CREATE TABLE messages (id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, payload TEXT NOT NULL, outgoing INTEGER NOT NULL, unread INTEGER NOT NULL, fingerprint TEXT, kind INTEGER NOT NULL DEFAULT 0, parts INTEGER NOT NULL DEFAULT 0, sent INTEGER NOT NULL DEFAULT 0, fail INTEGER NOT NULL DEFAULT 0, reports INTEGER NOT NULL DEFAULT 0, delivered INTEGER NOT NULL DEFAULT 0, state INTEGER NOT NULL DEFAULT 0)");
        d.execSQL("CREATE INDEX messages_time ON messages(ts,id)");
        d.execSQL("CREATE INDEX messages_fingerprint ON messages(fingerprint,ts)");
        createThreads(d);
    }
    private void createThreads(SQLiteDatabase d){
        d.execSQL("ALTER TABLE messages ADD COLUMN peer_key TEXT");
        d.execSQL("CREATE TABLE threads (peer_key TEXT PRIMARY KEY, label TEXT NOT NULL)");
        d.execSQL("CREATE INDEX messages_peer ON messages(peer_key,ts,id)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){
        if(next!=3||(old!=1&&old!=2))throw new IllegalStateException("SMS migration required");
        if(old==1){
        createThreads(d);
        // Preserve old ciphertext and IDs; reclassify only messages with a known address.
        try(Cursor c=d.rawQuery("SELECT id,payload,kind FROM messages",null)){
            while(c.moveToNext()){
                long id=c.getLong(0);String text=open(c.getString(1)),addr=null;int kind=c.getInt(2);
                try{
                    if(kind==1&&text.startsWith("From ")){int i=text.indexOf(":\n");if(i>5){addr=text.substring(5,i);text=text.substring(i+2);}}
                    else if(kind==2){SmsProtocol.Command cmd=SmsProtocol.parse(SmsProtocol.escape(text));addr=cmd.number;text=cmd.text;}
                    else if(kind==3&&text.startsWith("SMS to ")){int i=text.indexOf(": ");if(i>7){addr=text.substring(7,i);text="[Gateway] "+text.substring(i+2);}}
                }catch(IllegalArgumentException ignored){}
                if(addr!=null){String pk=ensureThread(d,addr);ContentValues v=new ContentValues();v.put("peer_key",pk);v.put("payload",seal(text));d.update("messages",v,"id=?",new String[]{Long.toString(id)});}
            }
        }catch(Exception e){throw new IllegalStateException("SMS history migration failed",e);}
        }
        // SQLiteOpenHelper wraps onUpgrade in a transaction. Preserve message IDs,
        // timestamps, ciphertext, unread state, carrier status and fingerprints.
        try{
            Map<String,String> labels=new LinkedHashMap<>();
            try(Cursor c=d.rawQuery("SELECT peer_key,label FROM threads",null)){
                while(c.moveToNext())labels.put(c.getString(0),open(c.getString(1)));
            }
            for(Map.Entry<String,String> e:labels.entrySet()){
                String canonical=ensureThread(d,e.getValue());
                if(!canonical.equals(e.getKey())){
                    ContentValues v=new ContentValues();v.put("peer_key",canonical);
                    d.update("messages",v,"peer_key=?",new String[]{e.getKey()});
                    d.delete("threads","peer_key=?",new String[]{e.getKey()});
                }
            }
        }catch(Exception e){throw new IllegalStateException("SMS identity migration failed",e);}
    }
    @Override public void onConfigure(SQLiteDatabase d){try(Cursor c=d.rawQuery("PRAGMA secure_delete=ON",null)){c.moveToFirst();}}
    // Use keyed encrypted-at-rest lookup; never write the phone number in plaintext SQLite columns.
    private String threadKey(String addr)throws Exception{return fingerprint("thread\0"+SmsProtocol.identity(addr));}
    private String ensureThread(SQLiteDatabase d,String addr)throws Exception{
        addr=SmsProtocol.identity(addr);String k=fingerprint(d,"thread\0"+addr);ContentValues v=new ContentValues();v.put("peer_key",k);v.put("label",seal(addr));d.insertWithOnConflict("threads",null,v,SQLiteDatabase.CONFLICT_IGNORE);return k;
    }
    @Override public synchronized String addRecipient(String raw)throws Exception{
        String a=SmsProtocol.identity(raw);SmsProtocol.direct(a,"test");ensureThread(getWritableDatabase(),a);return SmsProtocol.thread(a);
    }
    @Override public synchronized Map<String,String> contacts()throws Exception{
        LinkedHashMap<String,String> out=new LinkedHashMap<>();out.put(SmsProtocol.BUDDY,"New SMS (setup)");
        try(Cursor c=getReadableDatabase().rawQuery("SELECT label FROM threads ORDER BY rowid DESC LIMIT 200",null)){while(c.moveToNext()){String a=open(c.getString(0));out.put(SmsProtocol.thread(a),a);}}
        return out;
    }
    private SecretKey key()throws Exception{
        if(key!=null)return key;KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        Key old=ks.getKey(ALIAS,null);if(old instanceof SecretKey){key=(SecretKey)old;return key;}
        KeyGenerator kg=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());key=kg.generateKey();return key;
    }
    private String seal(String text)throws Exception{Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());c.updateAAD("gateway-sms-v1".getBytes(StandardCharsets.UTF_8));return Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(c.doFinal(text.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);}
    private String open(String s)throws Exception{String[] a=s.split(":",2);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(a[0],Base64.NO_WRAP)));c.updateAAD("gateway-sms-v1".getBytes(StandardCharsets.UTF_8));return new String(c.doFinal(Base64.decode(a[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);}
    private String meta(String k){try(Cursor c=getReadableDatabase().query("meta",new String[]{"v"},"k=?",new String[]{k},null,null,null)){return c.moveToFirst()?c.getString(0):null;}}
    private void meta(String k,String value){ContentValues v=new ContentValues();v.put("k",k);v.put("v",value);getWritableDatabase().insertWithOnConflict("meta",null,v,SQLiteDatabase.CONFLICT_REPLACE);}
    private String fingerprint(String s)throws Exception{return fingerprint(getWritableDatabase(),s);}
    private String fingerprint(SQLiteDatabase db,String s)throws Exception{
        String salt=null;try(Cursor c=db.query("meta",new String[]{"v"},"k=?",new String[]{"salt"},null,null,null)){if(c.moveToFirst())salt=c.getString(0);}
        if(salt==null){byte[] b=new byte[32];rng.nextBytes(b);salt=Base64.encodeToString(b,Base64.NO_WRAP);ContentValues v=new ContentValues();v.put("k","salt");v.put("v",salt);db.insertWithOnConflict("meta",null,v,SQLiteDatabase.CONFLICT_REPLACE);}
        byte[] key=Base64.decode(salt,Base64.NO_WRAP);Mac m=Mac.getInstance("HmacSHA256");m.init(new javax.crypto.spec.SecretKeySpec(key,"HmacSHA256"));return Base64.encodeToString(m.doFinal(s.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
    }
    private boolean enabled(){return vault.prefs.getBoolean("smsReceive",false);}
    @Override public boolean canSend(){return enabled()&&vault.prefs.getBoolean("smsSend",false)&&context.checkSelfPermission(android.Manifest.permission.SEND_SMS)==android.content.pm.PackageManager.PERMISSION_GRANTED;}
    @Override public synchronized boolean bindOwner(String tenant)throws Exception{
        if(!enabled())return false;
        String owner=fingerprint("owner\0"+tenant+"\0"+vault.prefs.getString("user","1001")+"\0"+vault.get("accountPassword",""));
        String saved=meta("owner");if(saved!=null&&!MessageDigest.isEqual(saved.getBytes(StandardCharsets.UTF_8),owner.getBytes(StandardCharsets.UTF_8)))return false;
        if(saved==null)meta("owner",owner);
        if(meta("welcome")==null){insert("New SMS: type a destination phone number only to add a contact. Reconnect UC if it does not appear in Contacts. Open the individual contact to send a message.",false,true,null,0,0,null);meta("welcome","1");}
        return true;
    }
    private Message insert(String text,boolean outgoing,boolean unread,String fp,int kind,int parts,String address)throws Exception{
        SQLiteDatabase d=getWritableDatabase();ContentValues v=new ContentValues();long now=System.currentTimeMillis();
        v.put("ts",now);v.put("payload",seal(text));v.put("outgoing",outgoing?1:0);v.put("unread",unread?1:0);v.put("kind",kind);v.put("parts",parts);if(fp!=null)v.put("fingerprint",fp);
        if(address!=null)v.put("peer_key",ensureThread(d,address));
        long id=d.insertOrThrow("messages",null,v);
        d.execSQL("DELETE FROM messages WHERE id IN (SELECT id FROM messages ORDER BY id DESC LIMIT -1 OFFSET "+MAX_ROWS+") AND (kind!=2 OR state!=0 OR ts<"+(now-86400000L)+")");
        return new Message(id,now,text,outgoing,address==null?SmsProtocol.BUDDY:SmsProtocol.thread(address));
    }
    private Message row(Cursor c)throws Exception{return new Message(c.getLong(0),c.getLong(1),open(c.getString(2)),c.getInt(3)==1,c.isNull(4)?SmsProtocol.BUDDY:SmsProtocol.thread(open(c.getString(4))));}
    private List<Message> query(String where,String[] args,String order,int limit)throws Exception{
        ArrayList<Message> rows=new ArrayList<>();int bytes=0;
        try(Cursor c=getReadableDatabase().query("messages LEFT JOIN threads ON messages.peer_key=threads.peer_key",new String[]{"id","ts","payload","outgoing","label"},where,args,null,null,order,Integer.toString(limit))){
            while(c.moveToNext()){Message m=row(c);int size=SmsProtocol.escape(m.text).getBytes(StandardCharsets.UTF_8).length+400;if(bytes+size>40000&&!rows.isEmpty())break;bytes+=size;rows.add(m);}
        }return rows;
    }
    @Override public synchronized List<Message> unread()throws Exception{return query("unread=1 AND outgoing=0 AND kind!=3",null,"id ASC",100);}
    @Override public synchronized List<Message> history(String peer,int limit,long begin,long end,boolean asc)throws Exception{
        String order=asc?"ts ASC,id ASC":"ts DESC,id DESC";
        if(SmsProtocol.BUDDY.equals(peer))return query("kind!=3 AND messages.peer_key IS NULL AND ts>=? AND ts<=?",new String[]{Long.toString(begin),Long.toString(end)},order,limit);
        return query("kind!=3 AND messages.peer_key=? AND ts>=? AND ts<=?",new String[]{threadKey(SmsProtocol.peerAddress(peer)),Long.toString(begin),Long.toString(end)},order,limit);
    }
    @Override public synchronized void read(long id){if(id<=0)return;ContentValues v=new ContentValues();v.put("unread",0);getWritableDatabase().update("messages",v,"id=? AND outgoing=0",new String[]{Long.toString(id)});}
    synchronized int count(){try(Cursor c=getReadableDatabase().rawQuery("SELECT count(*) FROM messages",null)){return c.moveToFirst()?c.getInt(0):0;}}
    synchronized void clear(){SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{d.delete("messages",null,null);d.delete("threads",null,null);d.delete("meta",null,null);d.setTransactionSuccessful();}finally{d.endTransaction();}}
    synchronized Message receive(String sender,String body,long stamp,String pduFingerprint)throws Exception{
        if(!enabled()||body==null||body.isEmpty())return null;
        sender=sender==null?"Unknown":sender.replaceAll("[\\r\\n\\x00]"," ").trim();if(sender.length()>80)sender=sender.substring(0,80);
        if(body.length()>12000)body=body.substring(0,12000)+" [truncated]";
        String fp=fingerprint("in\0"+pduFingerprint+"\0"+sender+"\0"+stamp+"\0"+body);
        try(Cursor c=getReadableDatabase().query("messages",new String[]{"id"},"fingerprint=? AND kind=1",new String[]{fp},null,null,null,"1")){if(c.moveToFirst())return null;}
        return insert(body,false,true,fp,1,0,sender);
    }
    @Override public synchronized Message send(String peer,String encoded)throws Exception{
        if(!canSend()||!GatewayService.running||GatewayService.stopping)throw new IllegalStateException();
        if(SmsProtocol.BUDDY.equals(peer))throw new IllegalArgumentException("Select individual SMS contact");
        SmsProtocol.Command command=SmsProtocol.direct(SmsProtocol.peerAddress(peer),encoded);
        try(Cursor c=getReadableDatabase().query("threads",new String[]{"peer_key"},"peer_key=?",new String[]{threadKey(command.number)},null,null,null,"1")){if(!c.moveToFirst())throw new SecurityException("Unknown SMS contact");}
        TelephonyManager tm=context.getSystemService(TelephonyManager.class);
        if(tm==null||tm.isEmergencyNumber(command.number))throw new IllegalArgumentException("Emergency number refused");
        int sub=SubscriptionManager.getDefaultSmsSubscriptionId();if(!SubscriptionManager.isValidSubscriptionId(sub))throw new IllegalStateException();
        SmsManager manager=SmsManager.getSmsManagerForSubscriptionId(sub);
        ArrayList<String> parts=manager.divideMessage(command.text);if(parts.isEmpty()||parts.size()>6)throw new IllegalArgumentException("Maximum six carrier segments");
        long now=System.currentTimeMillis();String fp=fingerprint("out\0"+command.number+"\0"+command.text);
        String legacyFp=fingerprint("out\0"+SmsProtocol.domesticAlias(command.number)+"\0"+command.text);
        // Never silently retry a carrier send. Suppress duplicate RPC retries for one minute.
        List<Message> old=query("kind=2 AND (fingerprint=? OR fingerprint=?) AND ts>=?",new String[]{fp,legacyFp,Long.toString(now-60000)},"id DESC",1);if(!old.isEmpty())return old.get(0);
        try(Cursor c=getReadableDatabase().rawQuery("SELECT count(*),coalesce(max(ts),0) FROM messages WHERE kind=2 AND ts>=?",new String[]{Long.toString(now-60000)})){if(c.moveToFirst()&&(c.getInt(0)>=6||now-c.getLong(1)<10000))throw new IllegalStateException();}
        Message m=insert(command.text,true,false,fp,2,parts.size(),command.number);
        ArrayList<PendingIntent> sent=new ArrayList<>(),delivery=new ArrayList<>();
        for(int i=0;i<parts.size();i++){sent.add(receipt(m.id,i,false));delivery.add(receipt(m.id,i,true));}
        try{
            if(parts.size()==1)manager.sendTextMessage(command.number,null,parts.get(0),sent.get(0),delivery.get(0));
            else manager.sendMultipartTextMessage(command.number,null,parts,sent,delivery);
            GatewayLog.add(context,"SMS submitted to Android radio; awaiting sent results; parts="+parts.size());
        }catch(Exception e){ContentValues v=new ContentValues();v.put("state",2);getWritableDatabase().update("messages",v,"id=?",new String[]{Long.toString(m.id)});GatewayLog.add(context,"SMS radio submission failed; no automatic retry");throw e;}
        return m;
    }
    private PendingIntent receipt(long id,int part,boolean delivery){
        Intent i=new Intent(context,SmsStatusReceiver.class).setAction(delivery?"org.persisca.gsmgateway.SMS_DELIVERY":"org.persisca.gsmgateway.SMS_SENT").setData(Uri.parse("gsmgateway://receipt/"+id+"/"+part));
        int flags=PendingIntent.FLAG_ONE_SHOT|PendingIntent.FLAG_UPDATE_CURRENT|(delivery&&Build.VERSION.SDK_INT>=31?PendingIntent.FLAG_MUTABLE:delivery?0:PendingIntent.FLAG_IMMUTABLE);
        return PendingIntent.getBroadcast(context,0,i,flags);
    }
    synchronized Message receipt(long id,int part,boolean delivery,boolean ok,boolean verified)throws Exception{
        if(id<=0||part<0||part>=6)return null;SQLiteDatabase d=getWritableDatabase();
        int n,s,f,r,dr,state;String destination=null;
        try(Cursor c=d.query("messages LEFT JOIN threads ON messages.peer_key=threads.peer_key",new String[]{"parts","sent","fail","reports","delivered","state","label"},"id=? AND kind=2",new String[]{Long.toString(id)},null,null,null)){
            if(!c.moveToFirst())return null;n=c.getInt(0);s=c.getInt(1);f=c.getInt(2);r=c.getInt(3);dr=c.getInt(4);state=c.getInt(5);if(!c.isNull(6))destination=open(c.getString(6));}
        if(part>=n||n<1||n>6)return null;int bit=1<<part,all=(1<<n)-1;ContentValues v=new ContentValues();String notice=null;
        if(delivery){if((r&bit)!=0)return null;r|=bit;if(ok&&verified)dr|=bit;v.put("reports",r);v.put("delivered",dr);if(r==all)notice=dr==all?"Delivery confirmed by carrier":"Delivery reports received; full delivery not confirmed";}
        else {if(((s|f)&bit)!=0||state==2)return null;if(ok)s|=bit;else f|=bit;v.put("sent",s);v.put("fail",f);if((s|f)==all){v.put("state",f==0?1:2);notice=f==0?"Sent by Android radio (delivery may be pending)":"Send failed or partial; no automatic retry";}}
        d.update("messages",v,"id=?",new String[]{Long.toString(id)});
        if(notice==null)return null;
        GatewayLog.add(context,"SMS carrier status: "+notice);
        return null; // Delivery metadata is not a message from the contact.
    }
}
