package com.recom3.workout;

import android.content.Context;
import android.os.Build;
import java.math.BigInteger;
import java.security.*;
import java.security.spec.AlgorithmParameterSpec;
import java.util.*;
import javax.security.auth.x500.X500Principal;

/** Non-exported OS Keystore key. Reflection keeps these optional APIs off the API-16 linking path. */
final class AndroidVaultKeys implements RememberedAccount.Keys {
    private static final String ALIAS = "com.recom3.workout.remembered-account.v1";
    private final Context context;
    AndroidVaultKeys(Context context) { this.context = context.getApplicationContext(); }
    public boolean available() { return Build.VERSION.SDK_INT >= 19 && Security.getProvider("AndroidKeyStore") != null; }
    private KeyStore store() throws GeneralSecurityException {
        try { KeyStore store = KeyStore.getInstance("AndroidKeyStore"); store.load(null); return store; }
        catch (java.io.IOException failure) { throw new GeneralSecurityException("Device key storage unavailable"); }
    }
    public PublicKey publicKey() throws GeneralSecurityException {
        synchronized (AndroidVaultKeys.class) {
            if (!available()) throw new GeneralSecurityException("Keystore/GCM unavailable");
            KeyStore store = store();
            if (!store.containsAlias(ALIAS)) generate();
            store = store();
            java.security.cert.Certificate certificate = store.getCertificate(ALIAS);
            if (certificate == null) throw new GeneralSecurityException("Device key unavailable");
            return certificate.getPublicKey();
        }
    }
    public PrivateKey privateKey() throws GeneralSecurityException {
        synchronized (AndroidVaultKeys.class) {
            if (!available()) throw new GeneralSecurityException("Keystore/GCM unavailable");
            Key key = store().getKey(ALIAS, null);
            if (!(key instanceof PrivateKey)) throw new GeneralSecurityException("Saved device key unavailable");
            return (PrivateKey)key;
        }
    }
    public void forget() throws GeneralSecurityException {
        synchronized (AndroidVaultKeys.class) { if (available()) { KeyStore store = store(); if (store.containsAlias(ALIAS)) store.deleteEntry(ALIAS); } }
    }
    private void generate() throws GeneralSecurityException {
        try {
            Object builder;
            Class<?> type;
            if (Build.VERSION.SDK_INT >= 23) {
                type = Class.forName("android.security.keystore.KeyGenParameterSpec$Builder");
                builder = type.getConstructor(String.class, int.class).newInstance(ALIAS, 3); // PURPOSE_ENCRYPT | PURPOSE_DECRYPT
                type.getMethod("setKeySize", int.class).invoke(builder, 2048);
                type.getMethod("setEncryptionPaddings", String[].class).invoke(builder, (Object)new String[]{"PKCS1Padding"});
            } else {
                type = Class.forName("android.security.KeyPairGeneratorSpec$Builder");
                builder = type.getConstructor(Context.class).newInstance(context);
                type.getMethod("setAlias", String.class).invoke(builder, ALIAS);
                type.getMethod("setKeySize", int.class).invoke(builder, 2048);
                type.getMethod("setSubject", X500Principal.class).invoke(builder, new X500Principal("CN=Workout remembered account"));
                type.getMethod("setSerialNumber", BigInteger.class).invoke(builder, BigInteger.ONE);
                Calendar start = Calendar.getInstance(); start.add(Calendar.DAY_OF_YEAR, -1);
                Calendar end = Calendar.getInstance(); end.add(Calendar.YEAR, 25);
                type.getMethod("setStartDate", Date.class).invoke(builder, start.getTime());
                type.getMethod("setEndDate", Date.class).invoke(builder, end.getTime());
            }
            AlgorithmParameterSpec spec = (AlgorithmParameterSpec)type.getMethod("build").invoke(builder);
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA", "AndroidKeyStore"); generator.initialize(spec); generator.generateKeyPair();
        } catch (Exception failure) { throw new GeneralSecurityException("Device key creation unavailable"); }
    }
}
