package org.persisca.gsmgateway;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Signed, phone-scoped, bounded lifetime grants; stable only for same local account and TLS identity. */
final class SipGrantCodec {
    static final long TTL_MS=900000L;
    private final byte[] key;
    private final SecureRandom rng=new SecureRandom();
    SipGrantCodec(byte[] secret){if(secret.length!=32)throw new IllegalArgumentException();key=secret.clone();}
    private byte[] mac(String message){
        try{Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(key,"HmacSHA256"));return m.doFinal(message.getBytes(StandardCharsets.UTF_8));}
        catch(GeneralSecurityException e){throw new IllegalStateException(e);}
    }
    private static String b64(byte[] b){return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
    String issue(String phone,long now){byte[] b=new byte[16];rng.nextBytes(b);String payload="v1."+Long.toString(now+TTL_MS)+"."+b64(b);return "Bearer "+payload+"."+b64(mac(phone+"\n"+payload));}
    boolean accepts(String token,String phone,long now){
        if(token==null||phone==null||phone.length()>256||token.length()>128||!token.startsWith("Bearer v1."))return false;
        try{
            String[] p=token.substring(7).split("\\.",-1);if(p.length!=4||!p[0].equals("v1")||!p[1].matches("[0-9]{1,16}")||!p[2].matches("[A-Za-z0-9_-]{22}")||!p[3].matches("[A-Za-z0-9_-]{43}"))return false;
            long expires=Long.parseLong(p[1]);if(expires<=now||expires-now>TTL_MS)return false;
            return MessageDigest.isEqual(mac(phone+"\n"+p[0]+"."+p[1]+"."+p[2]),Base64.getUrlDecoder().decode(p[3]));
        }catch(IllegalArgumentException e){return false;}
    }
    static byte[] scopedKey(byte[] secret,String user,String password,String spki){
        try{Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(secret,"HmacSHA256"));
            return m.doFinal(("gateway-sip-v1\n"+user.length()+":"+user+password.length()+":"+password+spki.length()+":"+spki).getBytes(StandardCharsets.UTF_8));}
        catch(GeneralSecurityException e){throw new IllegalStateException(e);}
    }
}
