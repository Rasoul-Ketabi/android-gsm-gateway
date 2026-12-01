package org.persisca.gsmgateway;
import android.content.Context;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import android.util.Base64;

/** Restore only the previously authenticated device for the same account and TLS public key. */
final class LpcIdentityStore implements LpcServer.RegistrationStore {
    private final SettingsVault vault;
    private final String scope,user;
    LpcIdentityStore(Context c,GatewayConfig cfg,String spki)throws Exception{
        vault=new SettingsVault(c);user=cfg.user;
        scope=Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest((cfg.user+"\n"+cfg.password+"\n"+spki).getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
    }
    @Override public synchronized void save(String phone,String token,String voip,String appid)throws Exception{
        JSONObject obj=new JSONObject().put("scope",scope).put("phone",phone).put("token",token).put("voip",voip).put("appid",appid);
        var e=vault.prefs.edit();vault.put(e,"lpcRegistration",obj.toString());if(!e.commit())throw new java.io.IOException("LPC registration save failed");
    }
    @Override public synchronized void clear()throws Exception{if(!vault.prefs.edit().remove("lpcRegistration").commit())throw new java.io.IOException("LPC clear failed");}
    synchronized String savedTenant()throws Exception{return restore(null);}
    synchronized String restore(LpcServer lpc)throws Exception{
        if(lpc!=null)lpc.restoreAuthorization(this,null,null,null,null);
        String raw=vault.get("lpcRegistration","");if(raw.isEmpty())return null;
        JSONObject j=new JSONObject(raw);if(!scope.equals(j.optString("scope")))return null;
        String p=j.optString("phone"),token=j.optString("token"),voip=j.optString("voip"),appid=j.optString("appid");
        String suffix="_"+user+"_phone";int i=p.lastIndexOf(suffix);
        if(i<0||!p.substring(i+suffix.length()).matches("[1-4]_webphone")||token.isEmpty()||token.length()>512||voip.isEmpty()||voip.length()>512||appid.isEmpty()||appid.length()>128)return null;
        String tenant=p.substring(0,i);if(!tenant.matches("[A-Za-z0-9._-]{0,64}"))return null;
        if(lpc!=null)lpc.restoreAuthorization(this,p,token,voip,appid);return tenant;
    }
}
