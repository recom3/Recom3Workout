package com.recom3.workout;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.SystemClock;
import java.io.*;

/** Optional Wi-Fi fallback. Uses existing outboxes and template consent, never a parallel session model. */
final class DirectWebSync {
    interface Wifi { boolean connected(); }
    private final Context context;
    private final CloudAccount account;
    private final CloudApi api;
    private final CloudReceipts receipts;
    private final Wifi wifi;
    private final File ownerFile;
    private volatile long routineAttempt = -1;
    private long credentialGeneration;
    private volatile String status = "Web sign-in required";
    DirectWebSync(final Context context) {
        this(context, new CloudApi(), new Wifi() {
            public boolean connected() {
                try {
                ConnectivityManager manager = (ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
                NetworkInfo network = manager == null ? null : manager.getActiveNetworkInfo();
                return network != null && network.isConnected() && network.getType() == ConnectivityManager.TYPE_WIFI;
                } catch (SecurityException unavailable) { return false; }
            }
        });
    }
    DirectWebSync(Context context, CloudApi api, Wifi wifi) {
        this.context = context; this.api = api; this.wifi = wifi;
        CloudAccount loaded;
        try { loaded = new CloudAccount(context.getFilesDir()); }
        catch (IOException failure) { loaded = null; status = "Web account unavailable"; }
        account = loaded; receipts = new CloudReceipts(context.getFilesDir());
        ownerFile = new File(context.getFilesDir(), "web-account/routine-owner");
    }
    String status() { return status; }
    boolean signedIn() { CloudAccount.Login value = account == null ? null : account.get(); return value != null && value.live(); }
    boolean configured() { return account != null && account.get() != null; }
    boolean wifiAvailable() { return wifi.connected(); }
    void requestDownload() { routineAttempt = -1; }
    boolean shouldDownload() { return signedIn() && wifi.connected() && (routineAttempt < 0 || SystemClock.elapsedRealtime() - routineAttempt >= 60000); }
    boolean stored(String id) throws IOException {
        CloudReceipts.Record record = receipts.read(id); return record != null && record.revision > 0 && record.flight.isEmpty();
    }
    String owner() { CloudAccount.Login value = account == null ? null : account.get(); return value == null ? "" : value.owner; }
    void login(String email, char[] password) throws IOException {
        try {
            if (account == null) throw new IOException("Web account storage unavailable");
            if (!wifi.connected()) throw new IOException("Connect glasses to Wi-Fi first");
            final long generation;
            synchronized (this) { generation = ++credentialGeneration; }
            CloudAccount.Login value = api.login(email, password, new CloudApi.Guard() {
                public void check() throws IOException {
                    synchronized (DirectWebSync.this) {
                        if (generation != credentialGeneration || !wifi.connected()) throw new IOException("Sign-in cancelled");
                    }
                }
            });
            synchronized (this) {
                if (generation != credentialGeneration) throw new IOException("Sign-in cancelled");
                account.save(value); status = "Signed in · Wi-Fi fallback enabled"; routineAttempt = -1;
            }
        }
        finally { java.util.Arrays.fill(password, '\0'); }
    }
    synchronized void logout() throws IOException {
        credentialGeneration++;
        if (account == null) throw new IOException("Account storage unavailable");
        account.clear(null);
        status = "Signed out · local results retained";
    }
    private CloudAccount.Login ready() {
        CloudAccount.Login value = account == null ? null : account.get();
        if (value == null || !value.live()) { status = "Web sign-in required"; return null; }
        if (!wifi.connected()) { status = "No Wi-Fi · saved locally"; return null; }
        return value;
    }
    boolean bound(String id) throws IOException { return receipts.read(id) != null; }
    boolean confirmed(String id, String hash) throws IOException { return receipts.confirmed(id, hash); }
    private CloudApi.Guard guard(final CloudAccount.Login login, final DynamicDelivery.Attempt attempt) {
        return new CloudApi.Guard() {
            public void check() throws IOException {
                if (!account.current(login) || !wifi.connected() || attempt != null && !attempt.valid() || Thread.currentThread().isInterrupted())
                    throw new IOException("Web operation cancelled");
            }
        };
    }
    DynamicDelivery.State upload(String id, String hash, byte[] bytes, DynamicDelivery.Attempt attempt) throws IOException {
        if (bytes.length > 20000) return DynamicDelivery.State.OVERSIZED;
        if (confirmed(id, hash)) return DynamicDelivery.State.CLOUD_STORED;
        final CloudAccount.Login login = ready();
        if (login == null) return signedIn() ? DynamicDelivery.State.NO_WIFI : DynamicDelivery.State.LOGIN_REQUIRED;
        CloudApi.Guard guard = guard(login, attempt); guard.check();
        CloudReceipts.Record prior;
        try { prior = receipts.begin(id, hash, login.owner); }
        catch (IOException conflict) { status = "Web account/revision conflict · result retained"; return DynamicDelivery.State.CLOUD_CONFLICT; }
        try {
            status = "Uploading result to Recom3 Web";
            int revision = api.post(id, bytes, hash, prior, login.token, guard);
            // A cancelled revision can advance the known server baseline, but never confirms newer local bytes.
            guard(login, null).check(); receipts.confirm(id, hash, login.owner, revision);
            if (attempt != null && !attempt.valid()) return DynamicDelivery.State.PENDING;
            status = "Stored on Recom3 Web"; return DynamicDelivery.State.CLOUD_STORED;
        } catch (CloudApi.Failure failure) {
            if (failure.http == 401) { account.clear(login); status = "Web session expired · sign in again"; return DynamicDelivery.State.LOGIN_REQUIRED; }
            if (failure.http == 409 || failure.http == 428) { status = "Web revision conflict · result retained"; return DynamicDelivery.State.CLOUD_CONFLICT; }
            status = failure.http == 413 ? "Web result too large · retained" : "Web rejected/retry pending · retained";
            return failure.http == 413 ? DynamicDelivery.State.OVERSIZED : DynamicDelivery.State.CLOUD_ERROR;
        } catch (IOException unavailable) { status = "Web retry pending · saved locally"; return DynamicDelivery.State.CLOUD_ERROR; }
    }
    void download(boolean bridgeAvailable, boolean force) {
        CloudAccount.Login login = ready();
        if (login == null) return;
        if (bridgeAvailable) { status = "ICE3 available · bridge preferred"; return; }
        long now = SystemClock.elapsedRealtime();
        if (!force && routineAttempt >= 0 && now - routineAttempt < 60000) return;
        routineAttempt = now;
        try {
            CloudApi.Guard guard = guard(login, null);
            byte[] bytes = api.routine(login.token, guard); guard.check();
            SyncFiles.recover(ownerFile);
            String oldOwner = ownerFile.exists() ? TemplateJson.utf8(SyncFiles.read(ownerFile, 16)) : "";
            TemplateReceiver.receiveDirect(context, bytes, !oldOwner.isEmpty() && !oldOwner.equals(login.owner));
            SyncFiles.write(ownerFile, login.owner.getBytes("UTF-8"));
            status = "Web routine saved · review in Workout";
        } catch (CloudApi.Failure failure) {
            if (failure.http == 401) {
                try { account.clear(login); } catch (IOException ignored) { /* API still rejects the credential. */ }
                status = "Web session expired · sign in again";
            } else status = failure.http == 404 ? "No Web routine saved" : "Web routine unavailable · retained";
        } catch (IOException failure) { status = "Routine retained · check Replace synced routine"; }
    }
}
