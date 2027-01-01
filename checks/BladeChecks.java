package com.recom3.workout;

import java.io.IOException;

public final class BladeChecks extends BladeExchange implements BladeExchange.Channel {
    private static final String ID = "44b7c131-65c7-4184-abbd-5be3154ade48";
    private Channel selected = this;
    private String mode = "";
    private int sessions;
    Channel channel() { return selected; }
    public WorkoutWire request(WorkoutWire request, long end, DynamicDelivery.Attempt revision) throws IOException {
        boolean probe = WorkoutWire.CAPABILITIES.equals(request.action);
        if (!probe) sessions++;
        if (mode.equals("drop")) return null;
        if (mode.equals("switch")) selected = null;
        if (mode.equals("edit")) revision.cancel();
        return new WorkoutWire(request.request + (mode.equals("stale") ? 1 : 0),
                mode.equals("sender") ? "unknown" : "com.recom3.snow3",
                probe ? WorkoutWire.CAPABILITIES_RESULT : WorkoutWire.STORED,
                mode.equals("hash") ? "invalid" : request.info,
                (probe ? WorkoutWire.CAPABILITIES_JSON : ID).getBytes("UTF-8"));
    }
    public static void main(String[] args) throws Exception {
        assert WorkoutBridge.Device.vuzix("vuzix", "Blade");
        assert WorkoutBridge.Device.vuzix("Other", "Vuzix");
        assert !WorkoutBridge.Device.vuzix("Recon Instruments", "Jet");
        BladeChecks link = new BladeChecks();
        SyncQueue.Entry entry = new SyncQueue.Entry(ID, 1, "{}", SyncQueue.State.PENDING);
        DynamicResults.Entry dynamic = new DynamicResults.Entry(ID, "{}".getBytes("UTF-8"));
        assert link.bridgeAvailable(1500);
        assert link.sendAndAwait(entry, 1, 1500);
        assert link.deliver(dynamic, new DynamicDelivery.Attempt(), 1500) == DynamicDelivery.State.STORED;
        for (String fault : new String[]{"drop", "stale", "sender", "hash", "switch"}) {
            link.mode = fault;
            assert !link.sendAndAwait(entry, 2, 1500);
        }
        assert !link.bridgeAvailable(1500);
        link.selected = link;
        int previous = link.sessions;
        link.mode = "edit";
        assert link.deliver(dynamic, new DynamicDelivery.Attempt(), 1500) != DynamicDelivery.State.STORED;
        assert link.sessions == previous;
        System.out.println("Blade transport checks passed");
    }
}
