package org.persisca.gsmgateway;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Local-only encrypted secrets. No plaintext fallback. */
final class SettingsVault {
    private static final String ALIAS="gsm-gateway-settings-v1";
    final SharedPreferences prefs;
    SettingsVault(Context c){prefs=c.getSharedPreferences("gateway-settings-v1",Context.MODE_PRIVATE);}
    private SecretKey key() throws Exception {synchronized(SettingsVault.class){
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        java.security.Key existing=ks.getKey(ALIAS,null);
        if(existing instanceof SecretKey)return (SecretKey)existing;
        KeyGenerator kg=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return kg.generateKey();
    }}
    byte[] sipSecret()throws Exception{synchronized(SettingsVault.class){
        String stored=get("sipSecret","");if(!stored.isEmpty())return Base64.decode(stored,Base64.NO_WRAP);
        byte[] key=new byte[32];new java.security.SecureRandom().nextBytes(key);SharedPreferences.Editor e=prefs.edit();put(e,"sipSecret",Base64.encodeToString(key,Base64.NO_WRAP));if(!e.commit())throw new java.io.IOException("Grant key storage failed");return key;
    }}
    void put(SharedPreferences.Editor editor,String name,String value)throws Exception{editor.putString(name,seal(name,value));}
    String seal(String name,String value)throws Exception{
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());
        cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
        byte[] ciphertext=cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(ciphertext,Base64.NO_WRAP);
    }
    String get(String name,String fallback)throws Exception{
        String raw=prefs.getString(name,null);if(raw==null)return fallback;
        return open(name,raw);
    }
    String open(String name,String raw)throws Exception{
        String[] parts=raw.split(":",-1);if(parts.length!=2)throw new IllegalStateException("Invalid vault data");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));
        cipher.updateAAD(name.getBytes(StandardCharsets.UTF_8));
        return new String(cipher.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
}
