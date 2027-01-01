package com.recom3.workout;

import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

/** Checks replies against the original socket and deadline, even across a reconnect. */
abstract class BladeExchange implements WorkoutBridge {
    interface Channel {
        WorkoutWire request(WorkoutWire frame, long end, DynamicDelivery.Attempt revision)
                throws IOException, InterruptedException;
    }
    abstract Channel channel();
    private final AtomicInteger next = new AtomicInteger(1);
    private int key() throws IOException {
        int id = next.getAndIncrement();
        if (id <= 0) throw new IOException("Request range exhausted");
        return id;
    }
    private static long end(long ms) {
        return System.nanoTime() + Math.min(10000L, Math.max(0L, ms)) * 1000000L;
    }
    private boolean matches(Channel link, WorkoutWire reply, String action, int id, long deadline) {
        return link == channel() && System.nanoTime() < deadline && reply != null
                && reply.request == id && "com.recom3.snow3".equals(reply.sender) && action.equals(reply.action);
    }
    private boolean probe(Channel link, long deadline, DynamicDelivery.Attempt revision)
            throws IOException, InterruptedException {
        if (link == null) return false;
        int id = key();
        WorkoutWire reply = link.request(new WorkoutWire(id, "com.recom3.workout", WorkoutWire.CAPABILITIES,
                "", new byte[0]), deadline, revision);
        return matches(link, reply, WorkoutWire.CAPABILITIES_RESULT, id, deadline) && reply.info.isEmpty()
                && Arrays.equals(reply.data, WorkoutWire.CAPABILITIES_JSON.getBytes("UTF-8"));
    }
    public boolean bridgeAvailable(long timeout) throws IOException, InterruptedException {
        return probe(channel(), end(timeout), new DynamicDelivery.Attempt());
    }
    public boolean sendAndAwait(SyncQueue.Entry entry, int request, long timeout)
            throws IOException, InterruptedException {
        Channel link = channel();
        if (link == null) return false;
        long deadline = end(timeout);
        int id = key();
        WorkoutWire reply = link.request(new WorkoutWire(id, "com.recom3.workout", WorkoutWire.SESSION,
                entry.hash, entry.json.getBytes("UTF-8")), deadline, new DynamicDelivery.Attempt());
        return matches(link, reply, WorkoutWire.STORED, id, deadline) && reply.confirms(entry, id);
    }
    public DynamicDelivery.State deliver(DynamicResults.Entry entry, DynamicDelivery.Attempt revision, long timeout)
            throws IOException, InterruptedException {
        if (entry.size() > 20000) return DynamicDelivery.State.OVERSIZED;
        Channel link = channel();
        long deadline = end(timeout);
        if (!revision.valid() || !probe(link, deadline, revision)) return DynamicDelivery.State.INCOMPATIBLE;
        if (!revision.valid() || link != channel()) return DynamicDelivery.State.ERROR;
        int id = key();
        WorkoutWire reply = link.request(new WorkoutWire(id, "com.recom3.workout", WorkoutWire.SESSION,
                entry.hash, entry.bytes()), deadline, revision);
        return revision.valid() && matches(link, reply, WorkoutWire.STORED, id, deadline)
                && entry.hash.equals(reply.info) && entry.id.equals(TemplateJson.utf8(reply.data))
                ? DynamicDelivery.State.STORED : DynamicDelivery.State.TIMEOUT;
    }
}
