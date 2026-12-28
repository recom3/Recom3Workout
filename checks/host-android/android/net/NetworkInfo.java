package android.net;
/** Host-only connectivity boundary. */
public class NetworkInfo {
    public boolean isConnected() { return false; }
    public int getType() { return -1; }
}
