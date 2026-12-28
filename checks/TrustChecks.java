package com.recom3.workout;

import java.io.*;
import java.security.KeyStore;
import java.security.cert.*;
import javax.net.ssl.*;

/** Trust composition checks use public CA data and synthetic decisions, never production credentials. */
public final class TrustChecks {
    private static int passed;
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); passed++; System.out.println("PASS " + label); }
    private interface Job { void run() throws Exception; }
    private static void rejects(Job job, String label) throws Exception {
        try { job.run(); throw new AssertionError(label); } catch (CertificateException expected) { check(true, label); }
    }
    private static final class Decision implements X509TrustManager {
        final boolean accept; final X509Certificate root; int servers, clients;
        Decision(boolean accept, X509Certificate root) { this.accept = accept; this.root = root; }
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException { servers++; if (!accept) throw new CertificateException("Synthetic rejection"); }
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException { clients++; if (!accept) throw new CertificateException("Synthetic rejection"); }
        public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[]{root}; }
    }
    public static void main(String[] args) throws Exception {
        final X509Certificate root = WorkoutTrust.root();
        check(WorkoutWire.sha256(root.getEncoded()).equals(WorkoutTrust.ROOT_SHA256) && root.getBasicConstraints() >= 0,
                "supplementary certificate is the published ISRG Root X1 CA");
        HostnameVerifier hostname = HttpsURLConnection.getDefaultHostnameVerifier();
        SSLSocketFactory stock = HttpsURLConnection.getDefaultSSLSocketFactory();
        SSLSocketFactory added = WorkoutTrust.factory();
        check(added != null && added == WorkoutTrust.factory(), "supplementary SSL context initializes and is reused");
        check(hostname == HttpsURLConnection.getDefaultHostnameVerifier() && stock == HttpsURLConnection.getDefaultSSLSocketFactory(),
                "trust supplement never replaces global hostname or SSL defaults");
        KeyStore oneRoot = KeyStore.getInstance(KeyStore.getDefaultType()); oneRoot.load(null, null); oneRoot.setCertificateEntry("root", root);
        final X509TrustManager actual = WorkoutTrust.manager(oneRoot);
        check(actual.getAcceptedIssuers().length == 1 && actual.getAcceptedIssuers()[0].equals(root), "extra PKIX manager trusts exactly one verified root");
        X509Certificate unrelated = null;
        for (X509Certificate candidate : WorkoutTrust.manager(null).getAcceptedIssuers()) if (!candidate.equals(root)) { unrelated = candidate; break; }
        if (unrelated == null) throw new AssertionError("Host platform needs another public CA for this negative test");
        final X509Certificate other = unrelated;
        rejects(new Job() { public void run() throws Exception { actual.checkServerTrusted(new X509Certificate[]{other}, other.getPublicKey().getAlgorithm()); } },
                "extra root manager rejects an unrelated public self-signed CA");
        Decision platform = new Decision(true, root), extra = new Decision(false, root);
        WorkoutTrust.combine(platform, extra).checkServerTrusted(new X509Certificate[]{root}, "RSA");
        check(platform.servers == 1 && extra.servers == 0, "existing platform trust succeeds without invoking supplementary validation");
        platform = new Decision(false, root); extra = new Decision(true, root);
        WorkoutTrust.combine(platform, extra).checkServerTrusted(new X509Certificate[]{root}, "RSA");
        check(platform.servers == 1 && extra.servers == 1, "untrusted platform path requires successful supplementary validation");
        final X509TrustManager denied = WorkoutTrust.combine(new Decision(false, root), new Decision(false, root));
        rejects(new Job() { public void run() throws Exception { denied.checkServerTrusted(new X509Certificate[]{root}, "RSA"); } }, "both validators rejecting cannot become a trusted server");
        final X509TrustManager combined = WorkoutTrust.combine(new Decision(true, root), new Decision(true, root));
        rejects(new Job() { public void run() throws Exception { combined.checkServerTrusted(null, "RSA"); } }, "null TLS chain is rejected before delegation");
        rejects(new Job() { public void run() throws Exception { combined.checkServerTrusted(new X509Certificate[0], "RSA"); } }, "empty TLS chain is rejected before delegation");
        rejects(new Job() { public void run() throws Exception { combined.checkServerTrusted(new X509Certificate[]{null}, "RSA"); } }, "null TLS certificate is rejected before delegation");
        rejects(new Job() { public void run() throws Exception { combined.checkServerTrusted(new X509Certificate[]{root}, ""); } }, "missing TLS auth type is rejected");
        rejects(new Job() { public void run() throws Exception { combined.checkServerTrusted(new X509Certificate[]{root}, null); } }, "null TLS auth type is rejected");
        check(combined.getAcceptedIssuers().length == 2, "composed manager retains issuer lists from both stores");
        final Decision clientPlatform = new Decision(false, root), clientExtra = new Decision(true, root);
        final X509TrustManager client = WorkoutTrust.combine(clientPlatform, clientExtra);
        rejects(new Job() { public void run() throws Exception { client.checkClientTrusted(new X509Certificate[]{root}, "RSA"); } }, "client authentication remains subject to platform trust");
        check(clientExtra.clients == 0, "server supplement does not expand client-certificate trust");
        System.out.println(passed + " HTTPS trust checks passed (offline; public certificates only)");
    }
}
