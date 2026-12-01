package org.persisca.gsmgateway;

import android.content.Context;
import java.nio.charset.StandardCharsets;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Account/TLS/tenant-scoped, encrypted local phonebook. */
final class PhonebookVault implements PrivatePhonebook.Storage {
    private final SettingsVault vault;
    private final byte[] scope;
    PhonebookVault(Context c,GatewayConfig cfg,String spki)throws Exception{
        vault=new SettingsVault(c);
        byte[] key=vault.sipSecret();
        try{scope=SipGrantCodec.scopedKey(key,cfg.user,cfg.password,spki);}finally{java.util.Arrays.fill(key,(byte)0);}
    }
    private String name(String tenant)throws Exception{
        Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(scope,"HmacSHA256"));
        return "phonebook-"+java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(m.doFinal(("phonebook\n"+tenant).getBytes(StandardCharsets.UTF_8)));
    }
    public String load(String tenant)throws Exception{return vault.get(name(tenant),"[]");}
    public void save(String tenant,String data)throws Exception{
        var e=vault.prefs.edit();vault.put(e,name(tenant),data);if(!e.commit())throw new java.io.IOException("Phonebook storage failed");
    }
}
