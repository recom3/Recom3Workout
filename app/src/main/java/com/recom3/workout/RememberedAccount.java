package com.recom3.workout;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.security.*;
import java.security.spec.AlgorithmParameterSpec;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/** Opt-in encrypted login, separate from bearer tokens, workouts and synchronization state. */
final class RememberedAccount {
    interface Keys {
        boolean available();
        PublicKey publicKey() throws GeneralSecurityException;
        PrivateKey privateKey() throws GeneralSecurityException;
        void forget() throws GeneralSecurityException;
    }
    static final class Credentials {
        final String username;
        final char[] password;
        Credentials(String username, char[] password) { this.username = username; this.password = password; }
        void clear() { Arrays.fill(password, '\0'); }
    }
    private static final Object FILES = new Object();
    private static final java.util.Map<String, Long> EPOCHS = new java.util.HashMap<String, Long>();
    private static final int MAGIC = 0x57564331, LIMIT = 4096;
    private final File file;
    private final Keys keys;
    RememberedAccount(File files, Keys keys) { file = new File(files, "web-account/remembered.enc"); this.keys = keys; }
    long begin() {
        synchronized (FILES) {
            long next = epoch() + 1; EPOCHS.put(file.getAbsolutePath(), next); return next;
        }
    }
    private long epoch() { Long value = EPOCHS.get(file.getAbsolutePath()); return value == null ? 0 : value; }
    boolean available() {
        if (!keys.available()) return false;
        try {
            Class.forName("javax.crypto.spec.GCMParameterSpec");
            Cipher.class.getMethod("updateAAD", byte[].class);
            Cipher.getInstance("AES/GCM/NoPadding");
            return true;
        } catch (Exception unsupported) { return false; }
    }
    Credentials load() throws IOException {
        synchronized (FILES) {
            SyncFiles.recover(file);
            if (!file.exists()) return null;
            byte[] data = SyncFiles.read(file, LIMIT);
            if (data.length == 0) return null;
            if (!available()) throw new IOException("Remembered account unavailable");
            return decode(data);
        }
    }
    void save(String username, char[] password) throws IOException {
        save(username, password, begin());
    }
    void save(String username, char[] password, long expectedEpoch) throws IOException {
        byte[] plain = null, key = new byte[16];
        try {
            if (!available()) throw new IOException("Remembering is not supported on this device");
            plain = encode(username, password);
            SecureRandom random = new SecureRandom(); random.nextBytes(key);
            byte[] iv = new byte[12]; random.nextBytes(iv);
            synchronized (FILES) {
                if (epoch() != expectedEpoch) throw new IOException("Remembering cancelled by a newer account action");
                Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
                rsa.init(Cipher.ENCRYPT_MODE, keys.publicKey());
                byte[] wrapped = rsa.doFinal(key);
                byte[] encrypted = aes(Cipher.ENCRYPT_MODE, key, iv).doFinal(plain);
                ByteArrayOutputStream bytes = new ByteArrayOutputStream(); DataOutputStream out = new DataOutputStream(bytes);
                out.writeInt(MAGIC); out.writeInt(wrapped.length); out.write(wrapped); out.write(iv);
                out.writeInt(encrypted.length); out.write(encrypted); out.close();
                byte[] record = bytes.toByteArray();
                // Verify actual provider decryption before replacing a previous remembered login.
                Credentials check = decode(record);
                try { if (!check.username.equals(username.trim()) || !Arrays.equals(check.password, password)) throw new IOException("Credential verification failed"); }
                finally { check.clear(); }
                SyncFiles.write(file, record);
                if (!Arrays.equals(record, SyncFiles.read(file, LIMIT))) throw new IOException("Credential readback failed");
            }
        } catch (GeneralSecurityException failure) { throw unavailable(); }
        catch (RuntimeException failure) { throw unavailable(); }
        finally { if (plain != null) Arrays.fill(plain, (byte)0); Arrays.fill(key, (byte)0); }
    }
    void forget() throws IOException {
        synchronized (FILES) {
            begin();
            erase();
        }
    }
    void forget(long expectedEpoch) throws IOException {
        synchronized (FILES) {
            if (epoch() != expectedEpoch) throw new IOException("Account action superseded");
            begin(); erase();
        }
    }
    private void erase() throws IOException {
        // A committed empty record prevents restoration of the previous backup after normal logout.
        SyncFiles.write(file, new byte[0]);
        try { keys.forget(); }
        catch (GeneralSecurityException failure) { throw unavailable(); }
        catch (RuntimeException failure) { throw unavailable(); }
    }
    private Credentials decode(byte[] record) throws IOException {
        byte[] key = null, plain = null;
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(record));
            if (record.length > LIMIT || in.readInt() != MAGIC) throw unavailable();
            int wrappedLength = in.readInt();
            if (wrappedLength < 128 || wrappedLength > 512 || wrappedLength > in.available() - 16) throw unavailable();
            byte[] wrapped = new byte[wrappedLength]; in.readFully(wrapped);
            byte[] iv = new byte[12]; in.readFully(iv);
            int length = in.readInt();
            if (length < 16 || length > 2048 || length != in.available()) throw unavailable();
            byte[] encrypted = new byte[length]; in.readFully(encrypted);
            Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding"); rsa.init(Cipher.DECRYPT_MODE, keys.privateKey()); key = rsa.doFinal(wrapped);
            if (key.length != 16) throw unavailable();
            plain = aes(Cipher.DECRYPT_MODE, key, iv).doFinal(encrypted);
            DataInputStream payload = new DataInputStream(new ByteArrayInputStream(plain));
            int nameLength = payload.readInt();
            if (nameLength < 1 || nameLength > 1024 || nameLength > payload.available() - 4) throw unavailable();
            byte[] name = new byte[nameLength]; payload.readFully(name);
            int passwordLength = payload.readInt();
            if (passwordLength < 1 || passwordLength > 50 || passwordLength != payload.available()) throw unavailable();
            byte[] secret = new byte[passwordLength]; payload.readFully(secret);
            try {
                String username = TemplateJson.utf8(name);
                if (username.trim().isEmpty() || username.length() > 254) throw unavailable();
                CharBuffer decoded = Charset.forName("UTF-8").newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(secret));
                char[] password = new char[decoded.remaining()]; decoded.get(password);
                if (decoded.hasArray()) Arrays.fill(decoded.array(), '\0');
                return new Credentials(username, password);
            } finally { Arrays.fill(secret, (byte)0); }
        } catch (GeneralSecurityException failure) { throw unavailable(); }
        catch (RuntimeException failure) { throw unavailable(); }
        finally { if (key != null) Arrays.fill(key, (byte)0); if (plain != null) Arrays.fill(plain, (byte)0); }
    }
    private static byte[] encode(String username, char[] password) throws IOException {
        if (username == null || username.trim().isEmpty() || username.trim().length() > 254 || password == null || password.length == 0)
            throw new IOException("Invalid remembered account");
        byte[] name = username.trim().getBytes("UTF-8");
        ByteBuffer encoded = Charset.forName("UTF-8").newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(password));
        byte[] secret = new byte[encoded.remaining()]; encoded.get(secret);
        try {
            if (secret.length > 50) throw new IOException("Password exceeds API limit");
            // Allocate once, so no extra plaintext copy remains in a growable stream buffer.
            ByteBuffer payload = ByteBuffer.allocate(8 + name.length + secret.length);
            payload.putInt(name.length).put(name).putInt(secret.length).put(secret); return payload.array();
        } finally { Arrays.fill(secret, (byte)0); if (encoded.hasArray()) Arrays.fill(encoded.array(), (byte)0); }
    }
    private static Cipher aes(int mode, byte[] key, byte[] iv) throws IOException, GeneralSecurityException {
        try {
            AlgorithmParameterSpec spec = (AlgorithmParameterSpec)Class.forName("javax.crypto.spec.GCMParameterSpec")
                    .getConstructor(int.class, byte[].class).newInstance(128, iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(mode, new SecretKeySpec(key, "AES"), spec);
            Cipher.class.getMethod("updateAAD", byte[].class).invoke(cipher, (Object)"Recom3Workout remembered account v1".getBytes("UTF-8"));
            return cipher;
        } catch (Exception failure) { throw unavailable(); }
    }
    private static IOException unavailable() { return new IOException("Saved account unavailable; forget it and sign in again"); }
}
