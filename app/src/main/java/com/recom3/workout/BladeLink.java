package com.recom3.workout;

import android.bluetooth.*;
import android.content.Context;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.UUID;
import java.util.concurrent.*;

/** Connect only to the selected bonded device while Workout is visible. */
final class BladeLink extends BladeExchange {
    private static final UUID ID = UUID.fromString("93cb085f-eac6-49ff-bbc7-c7c4728d67c8");
    private final Context app;
    private final Runnable connected;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private volatile Connection active;
    private volatile long generation;
    private Future<?> task;

    BladeLink(Context app, Runnable connected) { this.app = app; this.connected = connected; }
    Channel channel() {
        Connection link = active;
        return link != null && link.ready ? link : null;
    }
    synchronized void stop() {
        generation++;
        if (task != null) task.cancel(true);
        if (active != null) active.close();
        active = null;
    }
    synchronized void start(final String peer) {
        stop();
        if (!BluetoothAdapter.checkBluetoothAddress(peer)) return;
        final long epoch = generation;
        task = worker.submit(new Runnable() {
            public void run() {
                int delay = 2;
                while (epoch == generation) {
                    Connection link = null;
                    try {
                        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
                        if (adapter == null) return;
                        if (adapter.isEnabled()) {
                            BluetoothDevice device = adapter.getRemoteDevice(peer);
                            if (device.getBondState() != BluetoothDevice.BOND_BONDED) return;
                            link = new Connection(device.createRfcommSocketToServiceRecord(ID));
                            synchronized (BladeLink.this) {
                                if (epoch != generation) return;
                                active = link;
                            }
                            link.connect();
                            if (epoch != generation) return;
                            delay = 2;
                            connected.run();
                            link.readLoop();
                        }
                    } catch (IOException lost) { /* Existing sync worker handles web fallback. */ }
                    catch (SecurityException denied) { return; }
                    finally {
                        if (link != null) link.close();
                        synchronized (BladeLink.this) { if (active == link) active = null; }
                    }
                    if (epoch != generation) return;
                    try { Thread.sleep(delay * 1000L); }
                    catch (InterruptedException stopped) { return; }
                    delay = Math.min(30, delay * 2);
                }
            }
        });
    }

    private final class Connection implements Channel, Runnable {
        final BluetoothSocket socket;
        final Object output = new Object();
        volatile boolean ready;
        private int pending;
        private WorkoutWire answer;
        Connection(BluetoothSocket socket) { this.socket = socket; }
        public void run() { close(); }
        void close() {
            synchronized (this) { ready = false; notifyAll(); }
            try { socket.close(); } catch (IOException ignored) {}
        }
        void connect() throws IOException {
            Future<?> timeout = timer.schedule(this, 8, TimeUnit.SECONDS);
            try { socket.connect(); ready = true; }
            finally { timeout.cancel(false); }
        }
        void send(WorkoutWire frame, long end, DynamicDelivery.Attempt revision) throws IOException {
            byte[] data = frame.encode();
            synchronized (output) {
                long remaining = end - System.nanoTime();
                if (remaining <= 0 || channel() != this || !revision.valid()) throw new IOException();
                Future<?> timeout = timer.schedule(this, remaining, TimeUnit.NANOSECONDS);
                try {
                    OutputStream out = socket.getOutputStream();
                    synchronized (revision) {
                        if (!revision.valid() || channel() != this) throw new IOException();
                        out.write(data);
                        out.flush();
                    }
                } catch (IOException failed) { close(); throw failed; }
                finally { timeout.cancel(false); }
            }
        }
        public WorkoutWire request(WorkoutWire frame, long end, DynamicDelivery.Attempt revision)
                throws IOException, InterruptedException {
            synchronized (this) {
                if (pending != 0) throw new IOException("Concurrent sync");
                pending = frame.request;
                answer = null;
            }
            try {
                send(frame, end, revision);
                synchronized (this) {
                    while (ready && revision.valid() && answer == null) {
                        long remaining = end - System.nanoTime();
                        if (remaining <= 0) break;
                        TimeUnit.NANOSECONDS.timedWait(this, Math.min(remaining, 50000000L));
                    }
                    return answer;
                }
            } finally { synchronized (this) { pending = 0; answer = null; } }
        }
        void readLoop() throws IOException {
            DataInputStream input = new DataInputStream(socket.getInputStream());
            while (channel() == this) {
                int size = input.readInt();
                if (size < 20 || size > WorkoutWire.MAX_FRAME) throw new IOException();
                byte[] data = new byte[size];
                ByteBuffer.wrap(data).putInt(size);
                input.readFully(data, 4, size - 4);
                WorkoutWire frame = WorkoutWire.decode(data);
                if (channel() != this || !"com.recom3.snow3".equals(frame.sender)) throw new IOException();
                if (WorkoutWire.TEMPLATE.equals(frame.action) || WorkoutWire.ROUTINE_V2.equals(frame.action)) {
                    WorkoutWire receipt;
                    try { receipt = TemplateReceiver.receiveBlade(app, frame); }
                    catch (IOException rejected) { continue; }
                    send(receipt, System.nanoTime() + 3000000000L, new DynamicDelivery.Attempt());
                } else synchronized (this) {
                    if (pending > 0 && frame.request == pending && answer == null) {
                        answer = frame;
                        notifyAll();
                    }
                }
            }
        }
    }
}
