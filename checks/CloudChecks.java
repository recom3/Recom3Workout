package com.recom3.workout;

import android.content.*;
import java.io.*;
import java.net.URL;
import java.security.Principal;
import java.security.cert.Certificate;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;

/** Real client, receipts, fallback worker and routine import; only Android/network/server boundaries are synthetic. */
public final class CloudChecks {
    private static int passed;
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        passed++; System.out.println("PASS " + label);
    }
    private interface Job { void run() throws Exception; }
    private static void rejects(Job job, String label) throws Exception {
        try { job.run(); throw new AssertionError(label); } catch (IOException expected) { check(true, label); }
    }
    private static String token(String owner, long expires) throws Exception {
        return "e30." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"user_id\":" + owner + ",\"exp\":" + expires + ",\"iat\":1700000000,\"iss\":\"localhost\"}").getBytes("UTF-8")) + ".c2ln";
    }
    private static String token(String owner) throws Exception { return token(owner, System.currentTimeMillis() / 1000 + 3600); }
    private static final CloudApi.Guard ALLOW = new CloudApi.Guard() { public void check() {} };
    private static final class Reply {
        int http = 200; String body, type = "application/json", etag;
        Reply(int http, String body) { this.http = http; this.body = body; }
    }
    private static final class Fake extends HttpsURLConnection {
        final Server server; final ByteArrayOutputStream body = new ByteArrayOutputStream(); Reply reply;
        boolean disconnected;
        Fake(URL url, Server server) { super(url); this.server = server; }
        public OutputStream getOutputStream() { return body; }
        public int getResponseCode() throws IOException {
            if (getInstanceFollowRedirects()) throw new AssertionError("redirects disabled");
            if (getConnectTimeout() <= 0 || getReadTimeout() <= 0 || getUseCaches()) throw new AssertionError("bounded uncached requests");
            reply = server.reply(this); return reply.http;
        }
        public String getContentType() { return reply.type; }
        public int getContentLength() { try { return reply.body.getBytes("UTF-8").length; } catch (IOException e) { throw new AssertionError(e); } }
        public InputStream getInputStream() throws IOException { return new ByteArrayInputStream(server.fault.equals("utf8") ? new byte[]{(byte)255} : reply.body.getBytes("UTF-8")); }
        public String getHeaderField(String name) { return "ETag".equals(name) ? reply.etag : null; }
        public void disconnect() { disconnected = true; }
        public boolean usingProxy() { return false; }
        public void connect() {}
        public String getCipherSuite() { return "test-only"; }
        public Certificate[] getLocalCertificates() { return null; }
        public Certificate[] getServerCertificates() { return null; }
        public Principal getPeerPrincipal() { return null; }
        public Principal getLocalPrincipal() { return null; }
    }
    private static final class Server implements CloudApi.Connections {
        final List<Fake> requests = new ArrayList<Fake>();
        final Map<String, String> hashes = new HashMap<String, String>();
        final Map<String, Integer> revisions = new HashMap<String, Integer>();
        String owner = "7", fault = "", bundle = DynamicChecks.bundle(4);
        Runnable duringRequest;
        int postCount;
        public HttpsURLConnection open(URL url) throws IOException {
            if (!url.toString().startsWith(CloudApi.BASE)) throw new AssertionError("fixed HTTPS origin");
            Fake fake = new Fake(url, this); requests.add(fake); return fake;
        }
        Reply reply(Fake request) throws IOException {
            try {
                if (duringRequest != null) duringRequest.run();
                if (fault.equals("network")) throw new IOException("Synthetic offline boundary");
                if (fault.equals("401")) return new Reply(401, "");
                if (fault.equals("redirect")) return new Reply(302, "");
                String path = request.getURL().getPath();
                if (path.endsWith("/login")) {
                    check(request.getRequestMethod().equals("POST") && request.body.toString("UTF-8").contains("\"username\":\"person@example.test\"")
                            && request.getRequestProperty("Authorization") == null, "login uses existing JSON username/password endpoint without a bearer");
                    return new Reply(200, token(owner));
                }
                if (request.getRequestProperty("Authorization") == null) throw new AssertionError("authenticated call");
                if (path.endsWith("/template/v2")) {
                    check(CloudApi.ROUTINE_TYPE.equals(request.getRequestProperty("Accept")), "routine requests negotiated Jet bundle, not Web routine JSON");
                    Reply reply = new Reply(200, bundle); reply.type = CloudApi.ROUTINE_TYPE; return reply;
                }
                if (!path.endsWith("/sessions")) throw new AssertionError("existing routes only");
                postCount++;
                if (fault.equals("413")) return new Reply(413, "");
                if (fault.equals("409")) return new Reply(409, "");
                byte[] bytes = request.body.toByteArray(); String text = TemplateJson.utf8(bytes);
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"sessionId\":\"([^\"]+)\"").matcher(text);
                if (!m.find()) throw new AssertionError("session identity");
                String id = m.group(1), hash = WorkoutWire.sha256(bytes), old = hashes.get(id);
                int revision = revisions.containsKey(id) ? revisions.get(id) : 0;
                String result = "created", match = request.getRequestProperty("If-Match");
                if (old != null && old.equals(hash)) result = "unchanged";
                else {
                    if (revision > 0 && ! ("\"workout-session-" + revision + "\"").equals(match)) return new Reply(428, "");
                    if (revision == 0 && match != null) return new Reply(409, "");
                    result = revision == 0 ? "created" : "updated";
                    revision++; hashes.put(id, hash); revisions.put(id, revision);
                }
                if (fault.equals("lost")) throw new IOException("Server stored; response lost");
                String body = "{\"sessionId\":\"" + id + "\",\"status\":\"stored\",\"payloadSha256\":\""
                        + (fault.equals("hash") ? hash.replace('a', 'z') + "x" : hash) + "\",\"result\":\"" + result + "\",\"revision\":" + revision + "}";
                if (fault.equals("duplicate")) body = body.replace("{", "{\"status\":\"stored\",");
                if (fault.equals("revision")) body = body.replace("\"revision\":" + revision, "\"revision\":\"" + revision + "\"");
                if (fault.equals("uuid")) body = body.replace(id, UUID.randomUUID().toString());
                if (fault.equals("status")) body = body.replace("\"stored\"", "\"pending\"");
                if (fault.equals("result")) body = body.replace("\"created\"", "\"updated\"");
                if (fault.equals("large-response")) { char[] padding = new char[8193]; Arrays.fill(padding, ' '); body += new String(padding); }
                Reply reply = new Reply(old == null ? 201 : 200, body);
                reply.etag = "\"workout-session-" + (fault.equals("etag") ? revision + 1 : revision) + "\""; return reply;
            } catch (IOException e) { throw e; }
            catch (Exception e) { throw new IOException(e); }
        }
    }
    private static final class App extends Context {
        final File files; boolean bridge; final List<BroadcastReceiver> receivers = new ArrayList<BroadcastReceiver>();
        final List<IntentFilter> filters = new ArrayList<IntentFilter>(); int bridgeResults;
        App(File base) { files = new File(base, "cloud-" + UUID.randomUUID()); files.mkdirs(); }
        public File getFilesDir() { return files; }
        public synchronized Intent registerReceiver(BroadcastReceiver r, IntentFilter f) { receivers.add(r); filters.add(f); return null; }
        public synchronized void unregisterReceiver(BroadcastReceiver r) { int i = receivers.indexOf(r); if (i >= 0) { receivers.remove(i); filters.remove(i); } }
        synchronized void emit(Intent intent) {
            for (int i = 0; i < receivers.size(); i++) if (filters.get(i).hasAction(intent.getAction())) receivers.get(i).onReceive(this, intent);
        }
        public void sendBroadcast(Intent intent) {
            if (!bridge) return;
            try {
                WorkoutWire frame = WorkoutWire.decode(intent.getByteArrayExtra("HUDConnectivityMessage"));
                String action = frame.action.equals(WorkoutWire.CAPABILITIES) ? WorkoutWire.CAPABILITIES_RESULT : WorkoutWire.STORED;
                byte[] data;
                if (frame.action.equals(WorkoutWire.CAPABILITIES)) data = WorkoutWire.CAPABILITIES_JSON.getBytes("UTF-8");
                else {
                    bridgeResults++;
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"sessionId\":\"([^\"]+)\"").matcher(TemplateJson.utf8(frame.data));
                    if (!m.find()) throw new AssertionError(); data = m.group(1).getBytes("UTF-8");
                }
                emit(new Intent(action).putExtra("message", new WorkoutWire(frame.request, "com.recom3.snow3", action, frame.info, data).encode()));
            } catch (IOException invalid) { throw new AssertionError(invalid); }
        }
    }
    private static ExecutorService worker(WorkoutSync sync) throws Exception {
        java.lang.reflect.Field field = WorkoutSync.class.getDeclaredField("worker"); field.setAccessible(true); return (ExecutorService)field.get(sync);
    }
    public static void main(String[] args) throws Exception {
        File base = new File(args[0]);
        final App app = new App(base); final Server server = new Server(); final CloudApi api = new CloudApi(server);
        final boolean[] wifi = {true}; DirectWebSync.Wifi network = new DirectWebSync.Wifi() { public boolean connected() { return wifi[0]; } };
        DirectWebSync web = new DirectWebSync(app, api, network);
        char[] password = "synthetic-password".toCharArray(); web.login("person@example.test", password);
        check(password[0] == 0 && web.signedIn() && web.owner().equals("7"), "successful HTTPS login persists only the token and wipes caller password");
        check(new CloudAccount(app.files).get().owner.equals("7"), "app-private token survives process reconstruction");
        wifi[0] = false;
        final WorkoutSession session = DynamicTransportChecks.fixture(app.files);
        DynamicResults queue = new DynamicResults(app.files); final DynamicResults.Entry entry = queue.enqueue(session);
        check(web.upload(entry.id, entry.hash, entry.bytes(), null) == DynamicDelivery.State.NO_WIFI && server.postCount == 0,
                "Wi-Fi absence preserves dynamic original bytes without attempting HTTP");
        wifi[0] = true;
        check(web.upload(entry.id, entry.hash, entry.bytes(), null) == DynamicDelivery.State.CLOUD_STORED && server.postCount == 1,
                "four-exercise Dips result is confirmed by matching server receipt");
        check(Arrays.equals(server.requests.get(server.requests.size()-1).body.toByteArray(), entry.bytes()) && !queue.confirmed(entry),
                "cloud sends exact persisted bytes and never creates an ICE3 receipt");
        check(web.upload(entry.id, entry.hash, entry.bytes(), null) == DynamicDelivery.State.CLOUD_STORED && server.postCount == 1,
                "server-confirmed local payload does not upload twice");
        check(new DirectWebSync(app, api, network).confirmed(entry.id, entry.hash), "cloud confirmation survives process reconstruction");
        session.record(session.exercises()[0], 1, 7, 1700000000000L, "CORRECTED");
        DynamicResults.Entry edit = queue.enqueue(session);
        check(web.upload(edit.id, edit.hash, edit.bytes(), null) == DynamicDelivery.State.CLOUD_STORED
                && new CloudReceipts(app.files).read(edit.id).revision == 2, "known correction uses exact If-Match and advances server revision");
        web.logout(); check(new CloudAccount(app.files).get() == null && queue.current(edit), "logout persists without deleting a workout or receipt");
        server.owner = "8"; web.login("person@example.test", "synthetic-password".toCharArray());
        session.record(session.exercises()[0], 1, 8, 1700000000000L, "CORRECTED");
        DynamicResults.Entry otherAccount = queue.enqueue(session); int before = server.postCount;
        check(web.upload(otherAccount.id, otherAccount.hash, otherAccount.bytes(), null) == DynamicDelivery.State.CLOUD_CONFLICT && server.postCount == before,
                "an existing result cannot silently move to a newly signed-in account");
        server.owner = "7"; web.login("person@example.test", "synthetic-password".toCharArray());
        server.fault = "lost";
        check(web.upload(otherAccount.id, otherAccount.hash, otherAccount.bytes(), null) == DynamicDelivery.State.CLOUD_ERROR,
                "lost server receipt never marks the new local revision as stored");
        server.fault = "";
        check(web.upload(otherAccount.id, otherAccount.hash, otherAccount.bytes(), null) == DynamicDelivery.State.CLOUD_STORED
                && new CloudReceipts(app.files).read(entry.id).revision == 3, "retry of identical uncertain bytes accepts unchanged without duplicate creation");
        for (String fault : new String[]{"hash", "duplicate", "revision", "etag", "uuid", "status", "result", "utf8", "large-response", "redirect", "413", "409", "network"}) {
            WorkoutSession badSession = DynamicTransportChecks.fixture(app.files);
            DynamicResults.Entry bad = queue.enqueue(badSession); server.fault = fault;
            DynamicDelivery.State state = web.upload(bad.id, bad.hash, bad.bytes(), null);
            check(state != DynamicDelivery.State.CLOUD_STORED && !web.confirmed(bad.id, bad.hash) && queue.current(bad),
                    "invalid/failed " + fault + " response preserves local bytes and cannot confirm upload");
        }
        server.fault = "";
        WorkoutSession uncertainSession = DynamicTransportChecks.fixture(app.files); DynamicResults.Entry uncertain = queue.enqueue(uncertainSession);
        server.fault = "lost"; web.upload(uncertain.id, uncertain.hash, uncertain.bytes(), null); server.fault = "";
        uncertainSession.record(uncertainSession.exercises()[0], 1, 9, 1700000000000L, "CORRECTED");
        DynamicResults.Entry newer = queue.enqueue(uncertainSession); before = server.postCount;
        check(web.upload(newer.id, newer.hash, newer.bytes(), null) == DynamicDelivery.State.CLOUD_CONFLICT && before == server.postCount,
                "unknown server revision blocks replacement bytes rather than adopting an unverified revision");
        byte[] oversized = new byte[20001];
        check(web.upload(UUID.randomUUID().toString(), WorkoutWire.sha256(oversized), oversized, null) == DynamicDelivery.State.OVERSIZED,
                "20,001-byte result remains local without HTTP fragmentation");
        DynamicDelivery.Attempt cancelled = new DynamicDelivery.Attempt(); cancelled.cancel();
        final DynamicDelivery.Attempt cancelledAttempt = cancelled;
        rejects(new Job() { public void run() throws Exception { new DirectWebSync(app, api, new DirectWebSync.Wifi() { public boolean connected() { return true; } })
                .upload(entry.id, entry.hash, entry.bytes(), cancelledAttempt); } }, "cancelled local revision cannot submit stale bytes");
        server.fault = "401"; WorkoutSession expired = DynamicTransportChecks.fixture(app.files); DynamicResults.Entry expiredEntry = queue.enqueue(expired);
        check(web.upload(expiredEntry.id, expiredEntry.hash, expiredEntry.bytes(), null) == DynamicDelivery.State.LOGIN_REQUIRED
                && !web.signedIn() && new CloudAccount(app.files).get() == null, "HTTP 401 clears the saved credential and asks for sign-in without clearing results");
        server.fault = ""; web.login("person@example.test", "synthetic-password".toCharArray());
        int requests = server.requests.size(); web.download(true, true);
        check(server.requests.size() == requests, "available ICE3 bridge suppresses direct routine download");
        web.download(false, true);
        WorkoutTemplate routine = new TemplateStore(app.files).load();
        check(routine != null && routine.exercises().length == 4 && routine.exercises()[3].id.equals("dips")
                && RoutineConsent.needsReview(routine, ""), "direct negotiated routine reuses local catalog/profiles and requires existing HUD consent");
        server.bundle = "{\"schemaVersion\":2}"; web.download(false, true);
        check(new TemplateStore(app.files).load().hash.equals(routine.hash), "invalid downloaded routine preserves the complete previously saved routine");
        server.bundle = DynamicChecks.bundle(4); server.owner = "8"; web.login("person@example.test", "synthetic-password".toCharArray());
        web.download(false, true); check(web.status().contains("Replace"), "different direct account requires explicit routine context replacement");
        TemplateReceiver.allowReplacement(app); web.download(false, true);
        check(web.status().contains("saved"), "existing two-minute replacement consent allows a different account context without changing current workout");
        for (Fake fake : server.requests) check(fake.disconnected, "HTTPS connection is closed after each attempt");
        rejects(new Job() { public void run() throws Exception { CloudAccount.parse("not-a-token\r\nAuthorization: other"); } }, "malformed bearer/header injection is rejected");
        final CloudAccount.Login old = CloudAccount.parse(token("7", 1700000000));
        check(!old.live(), "expired JWT requires re-login before HTTP");
        final App corruptApp = new App(base); SyncFiles.write(new File(corruptApp.files, "web-account/token"), "broken".getBytes("UTF-8"));
        check(new CloudAccount(corruptApp.files).get() == null, "damaged saved credential fails closed while workouts remain available");
        final DirectWebSync activeWeb = new DirectWebSync(app, api, network);
        final WorkoutSession racing = DynamicTransportChecks.fixture(app.files);
        final DynamicResults.Entry racingEntry = queue.enqueue(racing);
        final DynamicDelivery.Attempt racingAttempt = new DynamicDelivery.Attempt();
        server.duringRequest = new Runnable() { public void run() { racingAttempt.cancel(); } };
        check(activeWeb.upload(racingEntry.id, racingEntry.hash, racingEntry.bytes(), racingAttempt) != DynamicDelivery.State.CLOUD_STORED,
                "cancellation during HTTP cannot confirm a superseded local revision");
        server.duringRequest = new Runnable() { public void run() { try { activeWeb.logout(); } catch (IOException e) { throw new AssertionError(e); } } };
        rejects(new Job() { public void run() throws Exception { activeWeb.login("person@example.test", "synthetic-password".toCharArray()); } },
                "logout during login prevents a late response from restoring the credential");
        check(!activeWeb.signedIn() && new CloudAccount(app.files).get() == null, "cancelled login stays signed out after reconstruction");
        server.duringRequest = null;

        // Production worker: bridge-first, then exact-byte HTTPS fallback, including legacy queue.
        for (boolean bridge : new boolean[]{true, false}) {
            App workerApp = new App(base); workerApp.bridge = bridge; Server boundary = new Server();
            new CloudAccount(workerApp.files).save(CloudAccount.parse(token("7")));
            WorkoutSync sync = new WorkoutSync(workerApp, new CloudApi(boundary), network);
            workerApp.emit(new Intent(ReconWorkoutTransport.LINK_STATE).putExtra("state", bridge ? 2 : 0));
            WorkoutSession pending = DynamicTransportChecks.fixture(workerApp.files); String originalCsv = pending.csv();
            sync.completed(pending); worker(sync).submit(new Runnable() { public void run() {} }).get(20, TimeUnit.SECONDS);
            check(sync.dynamicState(pending.id) == (bridge ? DynamicDelivery.State.STORED : DynamicDelivery.State.CLOUD_STORED)
                    && boundary.postCount == (bridge ? 0 : 1), "production worker " + (bridge ? "prefers ICE3 without HTTP" : "falls back to Web when bridge is unavailable"));
            check(pending.csv().equals(originalCsv), "fallback scheduling never edits the saved training model/CSV");
            if (!bridge) {
                Profile[] profiles = {new Profile(Exercise.PULL_UP), new Profile(Exercise.SQUAT), new Profile(Exercise.PUSH_UP)};
                for (Profile p : profiles) p.change(Profile.Setting.SETS, 1);
                WorkoutSession legacy = new WorkoutSession(profiles); legacy.begin(1700000000000L);
                for (Exercise exercise : legacy.exercises()) legacy.record(exercise, 1, 10, 1700000001000L, "TARGET");
                sync.completed(legacy); worker(sync).submit(new Runnable() { public void run() {} }).get(20, TimeUnit.SECONDS);
                check(sync.state(legacy.id) == SyncQueue.State.SYNCED && sync.legacyStatus(legacy.id).contains("Web"), "legacy result uses the same server endpoint while preserving its schema");
                WorkoutSync reopened = new WorkoutSync(workerApp, new CloudApi(boundary), network);
                workerApp.emit(new Intent(ReconWorkoutTransport.LINK_STATE).putExtra("state", 0));
                reopened.retrySaved(); worker(reopened).submit(new Runnable() { public void run() {} }).get(20, TimeUnit.SECONDS);
                check(reopened.legacyStatus(legacy.id).contains("Web"), "legacy cloud receipt is not mislabeled as ICE3 after restart");
                worker(reopened).shutdownNow();
            }
            worker(sync).shutdownNow();
        }
        System.out.println(passed + " Web fallback checks passed (synthetic boundaries; no production requests)");
    }
}
