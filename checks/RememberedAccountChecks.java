package com.recom3.workout;

import java.io.*;
import java.security.*;
import java.util.*;

/** Local encrypted storage and successful-login boundary; only synthetic credentials and in-memory keys. */
public final class RememberedAccountChecks {
    private static int passed;
    private static final String USER = "synthetic-person@example.test", PASSWORD = "synthetic-only-123";
    private interface Job { void run() throws Exception; }
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); passed++; System.out.println("PASS " + label); }
    private static void rejects(Job job, String label) throws Exception {
        try { job.run(); throw new AssertionError(label); } catch (IOException expected) { check(true, label); }
    }
    private static final class Keys implements RememberedAccount.Keys {
        KeyPair pair;
        int created, deleted;
        boolean enabled = true, fail, failForget;
        public boolean available() { return enabled; }
        public PublicKey publicKey() throws GeneralSecurityException {
            if (!enabled || fail) throw new GeneralSecurityException("Synthetic key failure");
            if (pair == null) { KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA"); generator.initialize(2048); pair = generator.generateKeyPair(); created++; }
            return pair.getPublic();
        }
        public PrivateKey privateKey() throws GeneralSecurityException {
            if (pair == null || fail) throw new GeneralSecurityException("Synthetic key absent"); return pair.getPrivate();
        }
        public void forget() throws GeneralSecurityException { if (failForget) throw new GeneralSecurityException("Synthetic erase failure"); pair = null; deleted++; }
    }
    private static final class Auth implements RememberedLogin.Authentication {
        boolean fail; int calls;
        public void signIn(String username, char[] password) throws IOException {
            calls++;
            if (!USER.equals(username) || !PASSWORD.equals(new String(password))) throw new AssertionError("Test login receives original synthetic credentials");
            Arrays.fill(password, '\0'); // Matches the production HTTP client consuming its request buffer.
            if (fail) throw new IOException("Synthetic authentication rejection");
        }
    }
    private static boolean empty(char[] chars) { for (char c : chars) if (c != 0) return false; return true; }
    private static File root(File base) { File root = new File(base, "remember-" + UUID.randomUUID()); root.mkdirs(); return root; }
    private static File record(File root) { return new File(root, "web-account/remembered.enc"); }
    private static void matches(RememberedAccount store, String user, String password, String label) throws Exception {
        RememberedAccount.Credentials read = store.load();
        try { check(read != null && user.equals(read.username) && password.equals(new String(read.password)), label); }
        finally { if (read != null) read.clear(); }
    }
    public static void main(String[] args) throws Exception {
        final File files = root(new File(args[0])); final Keys keys = new Keys(); final RememberedAccount vault = new RememberedAccount(files, keys);
        check(vault.available() && vault.load() == null && keys.created == 0 && !record(files).exists(), "default-off vault creates neither credentials nor a key");
        final Auth auth = new Auth(); char[] secret = PASSWORD.toCharArray();
        String message = RememberedLogin.signIn(vault, auth, USER, secret, true);
        check(auth.calls == 1 && message.contains("remembered") && empty(secret), "explicit successful sign-in remembers credentials and clears request password");
        matches(vault, USER, PASSWORD, "remembered password survives a client that clears the HTTP password buffer");
        byte[] first = SyncFiles.read(record(files), 4096);
        String encoded = new String(first, "ISO-8859-1");
        check(!encoded.contains(USER) && !encoded.contains(PASSWORD), "account file contains neither plaintext username nor password");
        matches(new RememberedAccount(files, keys), USER, PASSWORD, "fresh store instance restores both fields with the device key");
        RememberedAccount.Credentials loaded = vault.load(); loaded.clear(); check(empty(loaded.password), "loaded password has an explicit clear operation");
        vault.save(USER, PASSWORD.toCharArray()); byte[] second = SyncFiles.read(record(files), 4096);
        check(!Arrays.equals(first, second) && keys.created == 1, "each save uses fresh authenticated encryption while reusing the device wrapping key");
        vault.save("  " + USER + "  ", PASSWORD.toCharArray()); matches(vault, USER, PASSWORD, "stored email uses the same trimming as login");
        String unicode = "tëst-密码"; vault.save(USER, unicode.toCharArray()); matches(vault, USER, unicode, "valid UTF-8 password round-trips without truncation");
        StringBuilder max = new StringBuilder(); for (int i = 0; i < 50; i++) max.append('x');
        vault.save(USER, max.toString().toCharArray()); matches(vault, USER, max.toString(), "API's 50-byte password boundary is preserved");
        rejects(new Job() { public void run() throws Exception { vault.save(USER, new char[0]); } }, "empty password is rejected without replacing the saved login");
        rejects(new Job() { public void run() throws Exception { vault.save(" ", PASSWORD.toCharArray()); } }, "blank email is rejected");
        rejects(new Job() { public void run() throws Exception { char[] oversized = new char[51]; Arrays.fill(oversized, 'x'); vault.save(USER, oversized); } }, "password exceeding 50 UTF-8 bytes is rejected");
        rejects(new Job() { public void run() throws Exception { vault.save(USER, new char[]{'\ud800'}); } }, "malformed password Unicode is rejected");
        matches(vault, USER, max.toString(), "failed validation retains the previous encrypted login");
        vault.save(USER, PASSWORD.toCharArray());
        byte[] good = SyncFiles.read(record(files), 4096);
        // Authenticated storage must reject altered ciphertext and malformed envelopes.
        for (int offset : new int[]{0, 7, 15, 268, good.length - 1}) {
            byte[] corrupt = good.clone(); corrupt[offset] ^= 1; SyncFiles.write(record(files), corrupt);
            rejects(new Job() { public void run() throws Exception { vault.load(); } }, "altered envelope/authentication bytes cannot load a password");
            check(Arrays.equals(corrupt, SyncFiles.read(record(files), 4096)), "failed decryption does not destroy the retained encrypted record");
        }
        SyncFiles.write(record(files), Arrays.copyOf(good, 12));
        rejects(new Job() { public void run() throws Exception { vault.load(); } }, "truncated record fails closed");
        SyncFiles.write(record(files), new byte[4097]);
        rejects(new Job() { public void run() throws Exception { vault.load(); } }, "oversized credential record is bounded before parsing");
        SyncFiles.write(record(files), good);
        final Keys stranger = new Keys(); stranger.publicKey();
        rejects(new Job() { public void run() throws Exception { new RememberedAccount(files, stranger).load(); } }, "copying encrypted data to another device key cannot reveal credentials");
        KeyPair original = keys.pair; keys.pair = null;
        rejects(new Job() { public void run() throws Exception { vault.load(); } }, "missing device key is reported without generating a replacement during load");
        check(keys.created == 1, "reading never silently replaces a missing key"); keys.pair = original;
        keys.fail = true; char[] failurePassword = PASSWORD.toCharArray();
        message = RememberedLogin.signIn(vault, auth, USER, failurePassword, true);
        check(message.contains("Signed in") && message.contains("could not remember") && empty(failurePassword), "key-storage failure retains successful authentication and explicitly reports remembering failure");
        keys.fail = false; matches(vault, USER, PASSWORD, "failed encryption preserves the last usable encrypted account");
        Auth rejected = new Auth(); rejected.fail = true; final Auth failingAuth = rejected; final char[] rejectedPassword = PASSWORD.toCharArray();
        rejects(new Job() { public void run() throws Exception { RememberedLogin.signIn(vault, failingAuth, USER, rejectedPassword, true); } }, "failed authentication never overwrites remembered credentials");
        check(empty(rejectedPassword), "authentication failure clears the request password");
        matches(vault, USER, PASSWORD, "authentication failure preserves the previous successful remembered account");
        File token = new File(files, "web-account/token"), workout = new File(files, "workouts/retained.csv");
        SyncFiles.write(token, "synthetic-token-placeholder".getBytes("UTF-8")); SyncFiles.write(workout, "synthetic-workout-placeholder".getBytes("UTF-8"));
        vault.forget();
        check(vault.load() == null && keys.pair == null && record(files).length() == 0, "forget clears the encrypted record and removes its key");
        check(token.exists() && workout.exists(), "forgetting credentials retains the current token and workouts");
        matchesAfterResave(vault);
        if (!record(files).renameTo(new File(record(files).getPath() + ".bak"))) throw new AssertionError("backup fixture");
        matches(vault, USER, PASSWORD, "interrupted atomic-file backup recovers encrypted credentials");
        RememberedLogin.signIn(vault, auth, USER, PASSWORD.toCharArray(), false);
        check(vault.load() == null && keys.pair == null, "successful sign-in with remembering off removes an earlier saved account");
        vault.save(USER, PASSWORD.toCharArray());
        final CloudAccount tokenAccount = new CloudAccount(files);
        tokenAccount.save(new CloudAccount.Login("synthetic-token-placeholder", "7", System.currentTimeMillis() / 1000 + 3600));
        message = RememberedLogin.signOut(vault, new RememberedLogin.Logout() { public void signOut() throws IOException { tokenAccount.clear(null); } });
        check(tokenAccount.get() == null && vault.load() == null && keys.pair == null && message.contains("erased"), "sign-out clears the bearer and remembered account together");
        check(workout.exists(), "sign-out retains workout archives");
        vault.save(USER, PASSWORD.toCharArray());
        rejects(new Job() { public void run() throws Exception { RememberedLogin.signOut(vault, new RememberedLogin.Logout() {
            public void signOut() throws IOException { throw new IOException("Synthetic token storage failure"); }
        }); } }, "failed bearer logout is reported");
        check(vault.load() == null && keys.pair == null, "remembered account is still removed when bearer logout fails");
        vault.save(USER, PASSWORD.toCharArray()); keys.failForget = true;
        message = RememberedLogin.signOut(vault, new RememberedLogin.Logout() { public void signOut() throws IOException { tokenAccount.clear(null); } });
        check(message.contains("could not erase") && vault.load() == null, "key-deletion failure is reported without restoring saved fields");
        keys.failForget = false; vault.forget();
        message = RememberedLogin.signIn(vault, new RememberedLogin.Authentication() {
            public void signIn(String username, char[] password) throws IOException { vault.forget(); }
        }, USER, PASSWORD.toCharArray(), true);
        check(message.contains("could not remember") && vault.load() == null && keys.pair == null,
                "forget during authentication prevents a late successful response from resurrecting credentials");
        message = RememberedLogin.signIn(vault, new RememberedLogin.Authentication() {
            public void signIn(String username, char[] password) throws IOException { vault.save("new-account@example.test", "new-synthetic-password".toCharArray()); }
        }, USER, PASSWORD.toCharArray(), true);
        check(message.contains("could not remember"), "an older authentication cannot replace a newer remembered account");
        matches(vault, "new-account@example.test", "new-synthetic-password", "newer account wins over an older delayed sign-in");
        final long obsolete = vault.begin(); vault.save(USER, PASSWORD.toCharArray());
        rejects(new Job() { public void run() throws Exception { vault.forget(obsolete); } }, "stale opt-out cannot erase a newer successful remembered account");
        matches(vault, USER, PASSWORD, "latest credentials remain after a stale account action");
        vault.forget();
        final Keys unsupported = new Keys(); unsupported.enabled = false; final File oldFiles = root(new File(args[0]));
        final RememberedAccount old = new RememberedAccount(oldFiles, unsupported);
        check(!old.available(), "unsupported device disables remembering");
        rejects(new Job() { public void run() throws Exception { old.save(USER, PASSWORD.toCharArray()); } }, "unsupported device has no plaintext storage fallback");
        check(!record(oldFiles).exists() && unsupported.created == 0, "unsupported save writes no password and creates no key");
        check(RememberedLogin.signIn(old, auth, USER, PASSWORD.toCharArray(), false) == null, "ordinary token-only login remains available without the vault");
        System.out.println(passed + " remembered-account checks passed (synthetic credentials; no Android or production requests)");
    }
    private static void matchesAfterResave(RememberedAccount vault) throws Exception { vault.save(USER, PASSWORD.toCharArray()); matches(vault, USER, PASSWORD, "remembering again creates a fresh usable device key"); }
}
