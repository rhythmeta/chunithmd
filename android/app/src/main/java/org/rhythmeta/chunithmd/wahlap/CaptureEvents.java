package org.rhythmeta.chunithmd.wahlap;

/**
 * Bridge between the copied Java VPN stack and the Kotlin
 * {@link WahlapCapture} facade. Java code cannot call Kotlin {@code internal}
 * members reliably, so the facade registers a {@link Listener} here and the
 * Java classes report through the static helpers.
 */
final class CaptureEvents {

    interface Listener {
        boolean isDesiredRunning();

        /** Atomically reserves the single in-flight auth attempt. */
        boolean tryBeginHooking();

        void clearHooking();

        /** May block on network I/O; called on a hook-server thread. */
        String supplyAuthUrl() throws Exception;

        void onError(String message);

        void onVpnEstablished(long generation);

        void onVpnStopped(long generation, String errorMessage);
    }

    private static volatile Listener listener;

    private CaptureEvents() {
    }

    static void setListener(Listener newListener) {
        listener = newListener;
    }

    static boolean isDesiredRunning() {
        Listener l = listener;
        return l != null && l.isDesiredRunning();
    }

    static boolean tryBeginHooking() {
        Listener l = listener;
        return l != null && l.tryBeginHooking();
    }

    static void clearHooking() {
        Listener l = listener;
        if (l != null) l.clearHooking();
    }

    static String supplyAuthUrl() throws Exception {
        Listener l = listener;
        if (l == null) throw new IllegalStateException("WahlapCapture not started");
        return l.supplyAuthUrl();
    }

    static void onError(String message) {
        Listener l = listener;
        if (l != null) l.onError(message);
    }

    static void onVpnEstablished(long generation) {
        Listener l = listener;
        if (l != null) l.onVpnEstablished(generation);
    }

    static void onVpnStopped(long generation, String errorMessage) {
        Listener l = listener;
        if (l != null) l.onVpnStopped(generation, errorMessage);
    }
}
