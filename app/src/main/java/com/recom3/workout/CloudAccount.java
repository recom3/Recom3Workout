package com.recom3.workout;

import java.io.*;
import java.util.Map;

/** App-private bearer token; optional encrypted login fields are handled by RememberedAccount. */
final class CloudAccount {
    static final class Login {
        final String token, owner;
        final long expires;
        Login(String token, String owner, long expires) { this.token = token; this.owner = owner; this.expires = expires; }
        boolean live() { return expires > System.currentTimeMillis() / 1000L + 30; }
    }
    private final File file;
    private Login login;
    CloudAccount(File files) throws IOException {
        file = new File(files, "web-account/token");
        SyncFiles.recover(file);
        if (file.exists()) {
            try { login = parse(TemplateJson.utf8(SyncFiles.read(file, 8192))); }
            catch (IOException invalid) { login = null; } // Explicit sign-in may replace a damaged credential; workouts are unrelated.
        }
    }
    synchronized Login get() { return login; }
    synchronized boolean current(Login value) { return login != null && login.token.equals(value.token) && login.live(); }
    synchronized void save(Login value) throws IOException {
        if (!value.live()) throw new IOException("Expired login");
        SyncFiles.write(file, value.token.getBytes("UTF-8"));
        if (!value.token.equals(TemplateJson.utf8(SyncFiles.read(file, 8192)))) throw new IOException("Credential readback failed");
        login = value;
    }
    synchronized void clear(Login expected) throws IOException {
        if (expected != null && (login == null || !expected.token.equals(login.token))) return;
        // Empty durable record makes interrupted logout fail closed, including backup recovery.
        SyncFiles.write(file, new byte[0]); login = null;
    }
    static Login parse(String token) throws IOException {
        if (token.isEmpty()) return null;
        if (token.length() > 8192 || !token.matches("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+"))
            throw new IOException("Invalid login response");
        String middle = token.split("\\.")[1];
        ByteArrayOutputStream decoded = new ByteArrayOutputStream();
        int bits = 0, count = 0;
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        for (int i = 0; i < middle.length(); i++) {
            bits = (bits << 6) | alphabet.indexOf(middle.charAt(i)); count += 6;
            if (count >= 8) { count -= 8; decoded.write((bits >> count) & 255); }
        }
        Map<String, Object> claims = TemplateJson.parse(decoded.toByteArray(), 4096);
        Object raw = claims.get("user_id");
        String owner = raw instanceof String || raw instanceof Long ? raw.toString() : "";
        if (!owner.matches("[1-9][0-9]{0,9}") || Long.parseLong(owner) > Integer.MAX_VALUE) throw new IOException("Invalid account identity");
        long expires = TemplateJson.number(claims.get("exp"), 9007199254740991L);
        // Claims only scope local files and expiry. The server validates this JWT on every call.
        return new Login(token, owner, expires);
    }
}
