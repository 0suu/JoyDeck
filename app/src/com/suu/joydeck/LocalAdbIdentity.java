package com.suu.joydeck;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Date;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.security.auth.x500.X500Principal;
import org.bouncycastle.x509.X509V3CertificateGenerator;

final class LocalAdbIdentity {
    private static final String ALIAS="JoyDeck local pairing storage";
    private static final int IV_LENGTH=12;

    static KeyStore.PrivateKeyEntry load(Context context) throws Exception {
        KeyStore keyStore=KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if(!keyStore.containsAlias(ALIAS)){
            KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            generator.generateKey();
        }
        SecretKey storageKey=(SecretKey)keyStore.getKey(ALIAS,null);
        AtomicFile file=new AtomicFile(new File(context.getNoBackupFilesDir(),"local-adb-identity"));
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        if(file.getBaseFile().exists()){
            byte[] encrypted=file.readFully();
            if(encrypted.length<=IV_LENGTH+16)throw new IOException("Invalid local identity file");
            cipher.init(Cipher.DECRYPT_MODE,storageKey,new GCMParameterSpec(128,encrypted,0,IV_LENGTH));
            byte[] decoded=cipher.doFinal(encrypted,IV_LENGTH,encrypted.length-IV_LENGTH);
            try {
                ByteBuffer info=ByteBuffer.wrap(decoded);
                int keyLength=info.getInt();
                if(keyLength<=0||keyLength>=info.remaining())throw new IOException("Invalid local identity key");
                byte[] key=new byte[keyLength];info.get(key);
                PrivateKey privateKey;
                try{privateKey=KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(key));}
                finally{Arrays.fill(key,(byte)0);}
                Certificate certificate=CertificateFactory.getInstance("X.509").generateCertificate(
                    new ByteArrayInputStream(decoded,4+keyLength,decoded.length-4-keyLength));
                return new KeyStore.PrivateKeyEntry(privateKey,new Certificate[]{certificate});
            } finally {Arrays.fill(decoded,(byte)0);}
        }

        // Bundled Conscrypt needs a software RSA key for the Android pairing handshake.
        // Encrypt it at rest with a device-bound Android Keystore key.
        SecureRandom random=new SecureRandom();
        KeyPairGenerator rsa=KeyPairGenerator.getInstance("RSA");
        rsa.initialize(2048,random);
        KeyPair pair=rsa.generateKeyPair();
        X500Principal subject=new X500Principal("CN=JoyDeck");
        long now=System.currentTimeMillis();
        X509V3CertificateGenerator cert=new X509V3CertificateGenerator();
        cert.setSerialNumber(new BigInteger(128,random).add(BigInteger.ONE));
        cert.setIssuerDN(subject);cert.setSubjectDN(subject);
        cert.setNotBefore(new Date(now-86_400_000L));
        cert.setNotAfter(new Date(now+3_650L*86_400_000L));
        cert.setPublicKey(pair.getPublic());cert.setSignatureAlgorithm("SHA256withRSA");
        Certificate certificate=cert.generate(pair.getPrivate());
        byte[] certificateBytes=certificate.getEncoded(),privateBytes=pair.getPrivate().getEncoded();
        byte[] encoded=ByteBuffer.allocate(4+privateBytes.length+certificateBytes.length)
            .putInt(privateBytes.length).put(privateBytes).put(certificateBytes).array();
        byte[] encrypted;
        try {
            cipher.init(Cipher.ENCRYPT_MODE,storageKey);
            encrypted=cipher.doFinal(encoded);
        } finally {
            Arrays.fill(privateBytes,(byte)0);Arrays.fill(encoded,(byte)0);
        }
        byte[] iv=cipher.getIV();
        if(iv.length!=IV_LENGTH)throw new IOException("Unexpected local identity IV size");
        FileOutputStream out=file.startWrite();
        try{out.write(iv);out.write(encrypted);file.finishWrite(out);}
        catch(IOException e){file.failWrite(out);throw e;}
        return new KeyStore.PrivateKeyEntry(pair.getPrivate(),new Certificate[]{certificate});
    }
}
