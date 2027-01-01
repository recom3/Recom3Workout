package com.recom3.workout;

import java.io.IOException;

interface WorkoutBridge extends SyncBatch.Transport, DynamicDelivery.Transport {
    boolean bridgeAvailable(long timeoutMs) throws IOException, InterruptedException;

    interface Provider {
        boolean usesBlade();
        WorkoutBridge bridge(Runnable connected);
    }

    static final class Device {
        static boolean vuzix(String manufacturer, String brand) {
            return "vuzix".equalsIgnoreCase(manufacturer) || "vuzix".equalsIgnoreCase(brand);
        }
    }
}
