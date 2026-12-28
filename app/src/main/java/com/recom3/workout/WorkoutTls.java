package com.recom3.workout;

import java.io.IOException;
import java.net.*;
import javax.net.ssl.*;

/** Enable supported TLS 1.2 on older Android; never replaces trust managers or hostname checks. */
final class WorkoutTls extends SSLSocketFactory {
    private final SSLSocketFactory delegate;
    WorkoutTls(SSLSocketFactory delegate) { this.delegate = delegate; }
    private Socket configure(Socket socket) throws IOException {
        if (!(socket instanceof SSLSocket)) throw new IOException("TLS required");
        SSLSocket ssl = (SSLSocket)socket;
        java.util.List<String> safe = new java.util.ArrayList<String>();
        for (String protocol : ssl.getSupportedProtocols()) if (protocol.equals("TLSv1.2") || protocol.equals("TLSv1.3")) safe.add(protocol);
        if (safe.isEmpty()) { ssl.close(); throw new IOException("TLS 1.2 unavailable"); }
        ssl.setEnabledProtocols(safe.toArray(new String[safe.size()])); return ssl;
    }
    public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }
    public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }
    public Socket createSocket() throws IOException { return configure(delegate.createSocket()); }
    public Socket createSocket(Socket s, String host, int port, boolean close) throws IOException { return configure(delegate.createSocket(s, host, port, close)); }
    public Socket createSocket(String host, int port) throws IOException { return configure(delegate.createSocket(host, port)); }
    public Socket createSocket(String host, int port, InetAddress local, int localPort) throws IOException { return configure(delegate.createSocket(host, port, local, localPort)); }
    public Socket createSocket(InetAddress host, int port) throws IOException { return configure(delegate.createSocket(host, port)); }
    public Socket createSocket(InetAddress host, int port, InetAddress local, int localPort) throws IOException { return configure(delegate.createSocket(host, port, local, localPort)); }
}
