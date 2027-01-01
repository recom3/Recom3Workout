package com.recom3.workout;

import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.os.Build;
import android.view.View;
import android.widget.*;
import java.util.ArrayList;

/** Selection happens once per process. Recon never touches Android Bluetooth here. */
public final class WorkoutApp extends Application implements WorkoutBridge.Provider {
    private BladeLink blade;

    public boolean usesBlade() { return WorkoutBridge.Device.vuzix(Build.MANUFACTURER, Build.BRAND); }

    public WorkoutBridge bridge(Runnable connected) {
        if (!usesBlade())
            return new ReconWorkoutTransport(this, connected);
        blade = new BladeLink(this, connected);
        return blade;
    }

    private SharedPreferences prefs() { return getSharedPreferences("ice3v", MODE_PRIVATE); }
    void resumeBridge() {
        if (blade != null) blade.start(prefs().getString("peer", ""));
    }
    void pauseBridge() {
        if (blade != null) blade.stop();
    }

    void addPhonePicker(final Activity screen, LinearLayout form) {
        if (blade == null) return;
        final Button pick = new Button(screen);
        pick.setText(label());
        form.addView(pick);
        pick.setOnClickListener(new View.OnClickListener() {
            public void onClick(View view) {
                final ArrayList<String> peers = new ArrayList<String>();
                ArrayList<String> labels = new ArrayList<String>();
                peers.add("");
                labels.add("Wi-Fi only");
                try {
                    BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
                    if (adapter != null && adapter.isEnabled())
                        for (BluetoothDevice device : adapter.getBondedDevices()) {
                            peers.add(device.getAddress());
                            labels.add(device.getName() + " · " + device.getAddress().substring(12));
                        }
                } catch (SecurityException unavailable) {
                    Toast.makeText(screen, "Bluetooth access unavailable", Toast.LENGTH_SHORT).show();
                }
                new AlertDialog.Builder(screen).setTitle("Send results to ICE3V")
                    .setItems(labels.toArray(new String[labels.size()]), new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface dialog, int index) {
                            blade.stop();
                            prefs().edit().putString("peer", peers.get(index)).apply();
                            resumeBridge();
                            pick.setText(label());
                        }
                    }).show();
            }
        });
    }
    private String label() {
        String peer = prefs().getString("peer", "");
        return peer.isEmpty() ? "Choose ICE3V phone" : "ICE3V phone · " + peer.substring(12);
    }
}
