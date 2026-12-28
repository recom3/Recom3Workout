package com.recom3.workout;

import java.io.*;
import java.net.URL;
import java.util.Map;
import javax.net.ssl.HttpsURLConnection;

/** Fixed HTTPS origin, bounded bytes, platform PKIX plus a verified legacy CA, normal hostname checks. */
final class CloudApi {
    static final String BASE = "https://www.recom3.com/api/";
    static final String ROUTINE_TYPE = "application/vnd.recom3.workout-routine+json; version=2";
    interface Connections { HttpsURLConnection open(URL url) throws IOException; }
    interface Guard { void check() throws IOException; }
    static final class Failure extends IOException {
        final int http;
        Failure(int http) { super("Web request failed (" + http + ")"); this.http = http; }
    }
    static final class Response {
        final int http; final String type, etag; final byte[] bytes;
        Response(int http, String type, String etag, byte[] bytes) { this.http = http; this.type = type; this.etag = etag; this.bytes = bytes; }
    }
    private final Connections connections;
    CloudApi() { this(new Connections() {
        public HttpsURLConnection open(URL url) throws IOException {
            HttpsURLConnection c = (HttpsURLConnection) url.openConnection();
            c.setSSLSocketFactory(new WorkoutTls(WorkoutTrust.factory())); return c;
        }
    }); }
    CloudApi(Connections connections) { this.connections = connections; }
    CloudAccount.Login login(String email, char[] password, Guard guard) throws IOException {
        if (email == null || email.trim().isEmpty() || email.length() > 254 || password.length < 1
                || new String(password).getBytes("UTF-8").length > 50) {
            java.util.Arrays.fill(password, '\0');
            throw new IOException("Enter email and password (API limit: 50 UTF-8 bytes)");
        }
        byte[] body = ("{\"username\":" + JsonText.quote(email.trim()) + ",\"password\":" + JsonText.quote(new String(password)) + "}").getBytes("UTF-8");
        try {
            Response response = request("login", "POST", null, "application/json", body, null, 8192, guard);
            if (response.http != 200) throw new Failure(response.http);
            CloudAccount.Login value = CloudAccount.parse(TemplateJson.utf8(response.bytes).trim());
            if (value == null || !value.live()) throw new IOException("Invalid login response");
            return value;
        } finally { java.util.Arrays.fill(body, (byte)0); java.util.Arrays.fill(password, '\0'); }
    }
    byte[] routine(String token, Guard guard) throws IOException {
        Response response = request("me/workout/template/v2", "GET", token, ROUTINE_TYPE, null, null,
                WorkoutTemplate.MAX_WIRE, guard);
        if (response.http != 200) throw new Failure(response.http);
        if (response.type == null || !response.type.replace(" ", "").equalsIgnoreCase(ROUTINE_TYPE.replace(" ", "")))
            throw new IOException("Unsupported routine response");
        DynamicRoutine.parse(response.bytes); return response.bytes;
    }
    int post(String id, byte[] bytes, String hash, CloudReceipts.Record prior, String token, Guard guard) throws IOException {
        if (bytes.length > 20000 || !hash.equals(WorkoutWire.sha256(bytes))) throw new IOException("Invalid upload size/hash");
        Response response = request("me/workout/sessions", "POST", token, "application/json", bytes,
                prior.revision == 0 ? null : "\"workout-session-" + prior.revision + "\"", 8192, guard);
        if (response.http != 200 && response.http != 201) throw new Failure(response.http);
        if (response.type == null || !response.type.toLowerCase(java.util.Locale.US).startsWith("application/json")) throw new IOException("Invalid receipt type");
        Map<String, Object> receipt = TemplateJson.parse(response.bytes, 8192);
        TemplateJson.fields(receipt, "sessionId", "status", "payloadSha256", "result", "revision");
        int revision = (int) TemplateJson.number(receipt.get("revision"), Integer.MAX_VALUE);
        String result = String.valueOf(receipt.get("result"));
        long expected = prior.revision == 0 ? 1 : hash.equals(prior.hash) ? prior.revision : (long)prior.revision + 1;
        boolean valid = response.http == 201 && result.equals("created") && prior.revision == 0 && revision == 1
                || response.http == 200 && result.equals("unchanged") && revision == expected
                || response.http == 200 && result.equals("updated") && prior.revision > 0 && revision == expected && !hash.equals(prior.hash);
        if (!valid || !id.equals(receipt.get("sessionId")) || !hash.equals(receipt.get("payloadSha256"))
                || !"stored".equals(receipt.get("status")) || response.etag != null
                && !response.etag.equals("\"workout-session-" + revision + "\"")) throw new IOException("Invalid server receipt");
        return revision;
    }
    private Response request(String path, String method, String token, String accept, byte[] body, String match, int limit, Guard guard) throws IOException {
        guard.check();
        HttpsURLConnection c = connections.open(new URL(BASE + path));
        try {
            c.setInstanceFollowRedirects(false); c.setUseCaches(false); c.setConnectTimeout(5000); c.setReadTimeout(5000);
            c.setRequestMethod(method); c.setRequestProperty("Accept", accept); c.setRequestProperty("Accept-Encoding", "identity");
            if (token != null) {
                if (!token.matches("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+")) throw new IOException("Invalid token");
                c.setRequestProperty("Authorization", "Bearer " + token);
            }
            if (match != null) c.setRequestProperty("If-Match", match);
            if (body != null) {
                c.setDoOutput(true); c.setRequestProperty("Content-Type", "application/json; charset=utf-8"); c.setFixedLengthStreamingMode(body.length);
                guard.check(); OutputStream out = c.getOutputStream();
                try { guard.check(); out.write(body); } finally { out.close(); }
            }
            int http = c.getResponseCode(); guard.check();
            byte[] bytes = new byte[0];
            if (http == 200 || http == 201) {
                if (c.getContentLength() > limit) throw new IOException("Web response too large");
                InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream();
                long deadline = System.nanoTime() + 10000000000L;
                try {
                    byte[] buffer = new byte[2048]; int read;
                    while ((read = in.read(buffer)) != -1) {
                        guard.check();
                        if (out.size() + read > limit || System.nanoTime() >= deadline) throw new IOException("Web response limit");
                        out.write(buffer, 0, read);
                    }
                } finally { in.close(); }
                bytes = out.toByteArray();
            }
            guard.check(); return new Response(http, c.getContentType(), c.getHeaderField("ETag"), bytes);
        } finally { c.disconnect(); }
    }
}
