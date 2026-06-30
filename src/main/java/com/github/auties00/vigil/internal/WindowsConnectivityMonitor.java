package com.github.auties00.vigil.internal;

import com.github.auties00.vigil.internal.bindings.windows.Iphlpapi;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

/**
 * Event-driven Windows backend, using the IP Helper API in {@code Iphlpapi.dll} through the jextract-generated
 * {@link Iphlpapi} binding.
 *
 * <p>The event thread blocks in {@code NotifyAddrChange(NULL, NULL)}, which returns on every IPv4
 * address-table change, then re-reads the current connectivity level with
 * {@code GetNetworkConnectivityHint}; the host is online when that level is at least
 * {@code NetworkConnectivityLevelHintInternetAccess}. Both calls require no privilege and are available on
 * Windows 10 version 2004 and later.
 *
 * @implNote The downcall handles are resolved eagerly in the constructor so an unavailable API (an older
 * Windows build) surfaces to {@link Monitors}, which then falls back to polling, instead of failing later on
 * the event thread. The synchronous form of {@code NotifyAddrChange} cannot be cancelled, so
 * {@link #stopEventSource()} is a no-op and the daemon event thread exits on its next natural wakeup.
 */
final class WindowsConnectivityMonitor extends NativeConnectivityMonitor {
    private static final int NO_ERROR = 0;
    private static final int CONNECTIVITY_LEVEL_INTERNET_ACCESS = 3;
    private static final long HINT_BYTES = 16;

    /**
     * Constructs the monitor, loading {@code Iphlpapi.dll} and resolving its downcall handles.
     *
     * @throws UnsatisfiedLinkError if the library or either entry point cannot be resolved on this host
     */
    WindowsConnectivityMonitor() {
        super("vigil-monitor-windows");
        System.loadLibrary("Iphlpapi");
        Iphlpapi.NotifyAddrChange$handle();
        Iphlpapi.GetNetworkConnectivityHint$handle();
    }

    @Override
    void runEventLoop() {
        try (var arena = Arena.ofConfined()) {
            var hint = arena.allocate(HINT_BYTES);
            setOnline(queryOnline(hint));
            while (!isClosed()) {
                var rc = Iphlpapi.NotifyAddrChange(MemorySegment.NULL, MemorySegment.NULL);
                if (rc != NO_ERROR || isClosed()) {
                    break;
                }
                setOnline(queryOnline(hint));
            }
        }
    }

    @Override
    void stopEventSource() {
        // Nothing to unblock: synchronous NotifyAddrChange cannot be cancelled.
    }

    /**
     * Reads the current connectivity level into the reusable hint buffer.
     *
     * @param hint the reusable {@code NL_NETWORK_CONNECTIVITY_HINT} buffer
     * @return {@code true} if the level indicates internet access, or if the query fails (assumed online so a
     *         waiter is never wedged)
     */
    private boolean queryOnline(MemorySegment hint) {
        hint.fill((byte) 0);
        var rc = Iphlpapi.GetNetworkConnectivityHint(hint);
        if (rc != NO_ERROR) {
            return true;
        }
        var level = hint.get(ValueLayout.JAVA_INT, 0);
        return level >= CONNECTIVITY_LEVEL_INTERNET_ACCESS;
    }
}
