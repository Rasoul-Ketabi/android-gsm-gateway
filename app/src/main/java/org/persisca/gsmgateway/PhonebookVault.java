package org.persisca.gsmgateway;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Account/TLS/tenant-scoped AES-GCM files, with lazy migration of the old encrypted preference. */
final class PhonebookVault implements PrivatePhonebook.Storage {
    private final SettingsVault vault;
    private final byte[] scope;
    private final File dir;
    private static String currentScope;
    private static PrivatePhonebook currentBook;
    PhonebookVault(Context c,GatewayConfig cfg,String spki)throws Exception{
        vault=new SettingsVault(c);dir=new File(c.getFilesDir(),"private-phonebooks");
        byte[] key=vault.sipSecret();
        try{scope=SipGrantCodec.scopedKey(key,cfg.user,cfg.password,spki);}finally{java.util.Arrays.fill(key,(byte)0);}
    }
    static synchronized PrivatePhonebook book(Context c,GatewayConfig cfg,String spki)throws Exception{
        PhonebookVault v=new PhonebookVault(c,cfg,spki);String key=v.name("scope","");if(!key.equals(currentScope)){currentBook=new PrivatePhonebook(cfg.user,v);currentScope=key;}return currentBook;
    }
    private String name(String purpose,String tenant)throws Exception{
        Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(scope,"HmacSHA256"));
        return "phonebook-"+java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(m.doFinal((purpose+"\n"+tenant).getBytes(StandardCharsets.UTF_8)));
    }
    private String name(String tenant)throws Exception{if(!tenant.matches("[A-Za-z0-9._-]{0,64}"))throw new IllegalArgumentException("Invalid tenant");return name("phonebook",tenant);}
    private AtomicFile file(String name){return new AtomicFile(new File(dir,name+".enc"));}
    public String load(String tenant)throws Exception{
        String n=name(tenant);AtomicFile f=file(n);
        try(FileInputStream in=f.openRead()){
            if(in.getChannel().size()>24_000_000L)throw new IOException("Phonebook too large");
            ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int count;
            while((count=in.read(b))!=-1){if(out.size()+count>24_000_000)throw new IOException("Phonebook too large");out.write(b,0,count);}
            return vault.open(n,out.toString("UTF-8"));
        }catch(FileNotFoundException e){
            if(f.getBaseFile().exists()||new File(f.getBaseFile().getPath()+".bak").exists())throw e;
            return vault.get(n,"[]"); // legacy preference remains until first successful write
        }
    }
    public void save(String tenant,String data)throws Exception{
        String n=name(tenant);if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Phonebook storage unavailable");
        AtomicFile f=file(n);byte[] bytes=vault.seal(n,data).getBytes(StandardCharsets.UTF_8);
        FileOutputStream out=f.startWrite();try{out.write(bytes);f.finishWrite(out);}catch(Exception e){f.failWrite(out);throw e;}
        // Do not discard the legacy ciphertext before atomic file commit.
        vault.prefs.edit().remove(n).commit();
    }
    String lastTenant()throws Exception{return vault.get(name("last-tenant",""),null);}
    void rememberTenant(String tenant)throws Exception{
        name(tenant);String key=name("last-tenant","");if(tenant.equals(vault.get(key,null)))return;
        var e=vault.prefs.edit();vault.put(e,key,tenant);if(!e.commit())throw new IOException("Tenant save failed");
    }
    boolean autoSync(String tenant)throws Exception{return vault.prefs.getBoolean(name("sync",tenant),false);}
    void autoSync(String tenant,boolean enabled)throws Exception{if(!vault.prefs.edit().putBoolean(name("sync",tenant),enabled).commit())throw new IOException("Sync setting failed");}
}
