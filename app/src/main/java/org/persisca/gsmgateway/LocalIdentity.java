package org.persisca.gsmgateway;
import android.content.Context;
import java.io.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.math.BigInteger;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.*;
import org.bouncycastle.cert.jcajce.*;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;

/** A single local trust setup, not an online CA. CA signing key is never persisted. */
final class LocalIdentity {
    static File p12(Context c){return new File(c.getFilesDir(),"local-gateway.p12");}
    static File ca(Context c){return new File(c.getFilesDir(),"local-gateway-ca.cer");}
    static void generate(Context c,SettingsVault vault)throws Exception{
        if(vault.prefs.getBoolean("generatedIdentity",false)||p12(c).exists()||ca(c).exists())throw new IOException("Identity already exists; preserve existing trust");
        SecureRandom random=new SecureRandom();byte[] rnd=new byte[6];random.nextBytes(rnd);StringBuilder id=new StringBuilder("gsm-");for(byte b:rnd)id.append(String.format(Locale.ROOT,"%02x",b&255));String host=id+".local";
        byte[] secret=new byte[32];random.nextBytes(secret);String password=android.util.Base64.encodeToString(secret,android.util.Base64.NO_WRAP);Arrays.fill(secret,(byte)0);
        KeyPairGenerator gen=KeyPairGenerator.getInstance("RSA");gen.initialize(2048,random);KeyPair caKey=gen.generateKeyPair(),serverKey=gen.generateKeyPair();
        long now=System.currentTimeMillis();Date before=new Date(now-86400000L),after=new Date(now+365L*86400000);
        X500Name caName=new X500Name("CN=GSM Gateway "+id+" Local CA"),serverName=new X500Name("CN="+host);
        BouncyCastleProvider provider=new BouncyCastleProvider();
        JcaX509v3CertificateBuilder cb=new JcaX509v3CertificateBuilder(caName,serial(random),before,after,caName,caKey.getPublic());
        cb.addExtension(Extension.basicConstraints,true,new BasicConstraints(0));cb.addExtension(Extension.keyUsage,true,new KeyUsage(KeyUsage.keyCertSign|KeyUsage.cRLSign));
        X509Certificate cac=new JcaX509CertificateConverter().setProvider(provider).getCertificate(cb.build(new JcaContentSignerBuilder("SHA256withRSA").setProvider(provider).build(caKey.getPrivate())));
        JcaX509v3CertificateBuilder sb=new JcaX509v3CertificateBuilder(caName,serial(random),before,after,serverName,serverKey.getPublic());
        sb.addExtension(Extension.basicConstraints,true,new BasicConstraints(false));sb.addExtension(Extension.keyUsage,true,new KeyUsage(KeyUsage.digitalSignature|KeyUsage.keyEncipherment));sb.addExtension(Extension.extendedKeyUsage,false,new ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth));sb.addExtension(Extension.subjectAlternativeName,false,new GeneralNames(new GeneralName(GeneralName.dNSName,host)));
        X509Certificate cert=new JcaX509CertificateConverter().setProvider(provider).getCertificate(sb.build(new JcaContentSignerBuilder("SHA256withRSA").setProvider(provider).build(caKey.getPrivate())));
        cert.verify(cac.getPublicKey());char[] pw=password.toCharArray();
        android.util.AtomicFile f=new android.util.AtomicFile(p12(c)),g=new android.util.AtomicFile(ca(c));
        try{
            KeyStore ks=KeyStore.getInstance("PKCS12");ks.load(null,pw);ks.setKeyEntry("gateway",serverKey.getPrivate(),pw,new java.security.cert.Certificate[]{cert,cac});
            FileOutputStream out=f.startWrite();try{ks.store(out,pw);f.finishWrite(out);}catch(Exception e){f.failWrite(out);throw e;}
            out=g.startWrite();try{out.write(cac.getEncoded());g.finishWrite(out);}catch(Exception e){g.failWrite(out);throw e;}
            var e=vault.prefs.edit().putString("hostname",host).putBoolean("autoLan",true).putBoolean("generatedIdentity",true);vault.put(e,"certificatePassword",password);if(!e.commit())throw new IOException("Identity settings write failed");
        }catch(Exception e){f.delete();g.delete();throw e;}finally{Arrays.fill(pw,'\0');}
    }
    private static BigInteger serial(SecureRandom r){return new BigInteger(128,r).add(BigInteger.ONE);}
}
