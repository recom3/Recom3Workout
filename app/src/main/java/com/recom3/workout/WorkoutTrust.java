package com.recom3.workout;

import java.io.*;
import java.security.*;
import java.security.cert.*;
import javax.net.ssl.*;

/** App-scoped supplement for older Android trust stores; ordinary PKIX and hostname checks remain. */
final class WorkoutTrust {
    static final String ROOT_SHA256 = "96bcec06264976f37460779acf28c5a7cfe8a3c0aae11a8ffcee05c0bddf08c6";
    // Public CA certificate from https://letsencrypt.org/certs/isrgrootx1.pem (not a private key).
    private static final String ROOT_PEM =
            "-----BEGIN CERTIFICATE-----\n"
            + "MIIFazCCA1OgAwIBAgIRAIIQz7DSQONZRGPgu2OCiwAwDQYJKoZIhvcNAQELBQAw\n"
            + "TzELMAkGA1UEBhMCVVMxKTAnBgNVBAoTIEludGVybmV0IFNlY3VyaXR5IFJlc2Vh\n"
            + "cmNoIEdyb3VwMRUwEwYDVQQDEwxJU1JHIFJvb3QgWDEwHhcNMTUwNjA0MTEwNDM4\n"
            + "WhcNMzUwNjA0MTEwNDM4WjBPMQswCQYDVQQGEwJVUzEpMCcGA1UEChMgSW50ZXJu\n"
            + "ZXQgU2VjdXJpdHkgUmVzZWFyY2ggR3JvdXAxFTATBgNVBAMTDElTUkcgUm9vdCBY\n"
            + "MTCCAiIwDQYJKoZIhvcNAQEBBQADggIPADCCAgoCggIBAK3oJHP0FDfzm54rVygc\n"
            + "h77ct984kIxuPOZXoHj3dcKi/vVqbvYATyjb3miGbESTtrFj/RQSa78f0uoxmyF+\n"
            + "0TM8ukj13Xnfs7j/EvEhmkvBioZxaUpmZmyPfjxwv60pIgbz5MDmgK7iS4+3mX6U\n"
            + "A5/TR5d8mUgjU+g4rk8Kb4Mu0UlXjIB0ttov0DiNewNwIRt18jA8+o+u3dpjq+sW\n"
            + "T8KOEUt+zwvo/7V3LvSye0rgTBIlDHCNAymg4VMk7BPZ7hm/ELNKjD+Jo2FR3qyH\n"
            + "B5T0Y3HsLuJvW5iB4YlcNHlsdu87kGJ55tukmi8mxdAQ4Q7e2RCOFvu396j3x+UC\n"
            + "B5iPNgiV5+I3lg02dZ77DnKxHZu8A/lJBdiB3QW0KtZB6awBdpUKD9jf1b0SHzUv\n"
            + "KBds0pjBqAlkd25HN7rOrFleaJ1/ctaJxQZBKT5ZPt0m9STJEadao0xAH0ahmbWn\n"
            + "OlFuhjuefXKnEgV4We0+UXgVCwOPjdAvBbI+e0ocS3MFEvzG6uBQE3xDk3SzynTn\n"
            + "jh8BCNAw1FtxNrQHusEwMFxIt4I7mKZ9YIqioymCzLq9gwQbooMDQaHWBfEbwrbw\n"
            + "qHyGO0aoSCqI3Haadr8faqU9GY/rOPNk3sgrDQoo//fb4hVC1CLQJ13hef4Y53CI\n"
            + "rU7m2Ys6xt0nUW7/vGT1M0NPAgMBAAGjQjBAMA4GA1UdDwEB/wQEAwIBBjAPBgNV\n"
            + "HRMBAf8EBTADAQH/MB0GA1UdDgQWBBR5tFnme7bl5AFzgAiIyBpY9umbbjANBgkq\n"
            + "hkiG9w0BAQsFAAOCAgEAVR9YqbyyqFDQDLHYGmkgJykIrGF1XIpu+ILlaS/V9lZL\n"
            + "ubhzEFnTIZd+50xx+7LSYK05qAvqFyFWhfFQDlnrzuBZ6brJFe+GnY+EgPbk6ZGQ\n"
            + "3BebYhtF8GaV0nxvwuo77x/Py9auJ/GpsMiu/X1+mvoiBOv/2X/qkSsisRcOj/KK\n"
            + "NFtY2PwByVS5uCbMiogziUwthDyC3+6WVwW6LLv3xLfHTjuCvjHIInNzktHCgKQ5\n"
            + "ORAzI4JMPJ+GslWYHb4phowim57iaztXOoJwTdwJx4nLCgdNbOhdjsnvzqvHu7Ur\n"
            + "TkXWStAmzOVyyghqpZXjFaH3pO3JLF+l+/+sKAIuvtd7u+Nxe5AW0wdeRlN8NwdC\n"
            + "jNPElpzVmbUq4JUagEiuTDkHzsxHpFKVK7q4+63SM1N95R1NbdWhscdCb+ZAJzVc\n"
            + "oyi3B43njTOQ5yOf+1CceWxG1bQVs5ZufpsMljq4Ui0/1lvh+wjChP4kqKOJ2qxq\n"
            + "4RgqsahDYVvTH9w7jXbyLeiNdd8XM2w9U/t7y0Ff/9yi0GE44Za4rF2LN9d11TPA\n"
            + "mRGunUHBcnWEvgJBQl9nJEiU0Zsnvgc/ubhPgXRR4Xq37Z0j4r7g1SgEEzwxA57d\n"
            + "emyPxgcYxn/eR44/KJ4EBs+lVDR3veyJm+kXQ99b21/+jh5Xos1AnX5iItreGCc=\n"
            + "-----END CERTIFICATE-----\n";
    private static SSLSocketFactory cached;
    static X509Certificate root() throws GeneralSecurityException, IOException {
        X509Certificate root = (X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(
                new ByteArrayInputStream(ROOT_PEM.getBytes("UTF-8")));
        if (!ROOT_SHA256.equals(hex(MessageDigest.getInstance("SHA-256").digest(root.getEncoded()))) || root.getBasicConstraints() < 0)
            throw new CertificateException("Unexpected supplementary CA");
        root.checkValidity(); root.verify(root.getPublicKey()); return root;
    }
    static X509TrustManager manager(KeyStore store) throws GeneralSecurityException {
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(store);
        for (TrustManager manager : factory.getTrustManagers()) if (manager instanceof X509TrustManager) return (X509TrustManager)manager;
        throw new GeneralSecurityException("X509 trust manager unavailable");
    }
    static synchronized SSLSocketFactory factory() throws IOException {
        if (cached != null) return cached;
        try {
            KeyStore extra = KeyStore.getInstance(KeyStore.getDefaultType()); extra.load(null, null);
            extra.setCertificateEntry("isrg-root-x1", root());
            SSLContext tls = SSLContext.getInstance("TLS");
            tls.init(null, new TrustManager[]{combine(manager(null), manager(extra))}, null);
            cached = tls.getSocketFactory(); return cached;
        } catch (GeneralSecurityException failure) { throw new IOException("HTTPS trust configuration unavailable", failure); }
    }
    static X509TrustManager combine(final X509TrustManager platform, final X509TrustManager extra) {
        return new X509TrustManager() {
            public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                if (chain == null || chain.length == 0 || authType == null || authType.isEmpty()) throw new CertificateException("Missing TLS identity");
                for (X509Certificate certificate : chain) {
                    if (certificate == null) throw new CertificateException("Invalid TLS chain");
                    certificate.checkValidity();
                }
                try { platform.checkServerTrusted(chain, authType); }
                catch (CertificateException untrusted) { extra.checkServerTrusted(chain, authType); }
            }
            public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException { platform.checkClientTrusted(chain, authType); }
            public X509Certificate[] getAcceptedIssuers() {
                X509Certificate[] stock = platform.getAcceptedIssuers(), added = extra.getAcceptedIssuers();
                X509Certificate[] result = new X509Certificate[stock.length + added.length];
                System.arraycopy(stock, 0, result, 0, stock.length); System.arraycopy(added, 0, result, stock.length, added.length); return result;
            }
        };
    }
    private static String hex(byte[] bytes) {
        StringBuilder text = new StringBuilder();
        for (byte value : bytes) text.append(String.format(java.util.Locale.US, "%02x", value & 255)); return text.toString();
    }
}
