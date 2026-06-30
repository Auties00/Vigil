package com.github.auties00.vigil.internal;

/**
 * Base for the native, event-driven monitors that learn of connectivity changes by blocking on an
 * operating-system event source on a dedicated daemon thread and then re-probing the current state.
 *
 * <p>The event thread is a platform thread, not a virtual one, because it spends the session blocked inside
 * a native downcall and must not pin a virtual-thread carrier; it is a daemon so a thread still parked in an
 * uninterruptible native call (for example Windows {@code NotifyAddrChange}) cannot keep the JVM alive.
 */
abstract class NativeConnectivityMonitor extends BaseConnectivityMonitor {
    /**
     * Diagnostic name for the daemon event thread.
     */
    private final String eventThreadName;

    /**
     * Constructs a native monitor whose event thread carries the given name.
     *
     * @param eventThreadName the diagnostic name for the daemon event thread
     */
    NativeConnectivityMonitor(String eventThreadName) {
        this.eventThreadName = eventThreadName;
    }

    @Override
    public final boolean isEventDriven() {
        return true;
    }

    @Override
    final void doStart() {
        Thread.ofPlatform()
                .name(eventThreadName)
                .daemon(true)
                .start(() -> {
                    try {
                        runEventLoop();
                    } catch (Throwable throwable) {
                        if (!isClosed()) {
                            System.getLogger(getClass().getName())
                                    .log(System.Logger.Level.WARNING, "Native connectivity event loop stopped", throwable);
                        }
                    }
                });
    }

    @Override
    final void doStop() {
        stopEventSource();
    }

    /**
     * Opens the OS event source, performs an initial {@link #setOnline(boolean) probe}, then blocks on each
     * change and re-probes until {@link #isClosed()} is true.
     *
     * @throws Exception if the native event source cannot be opened or read
     */
    abstract void runEventLoop() throws Exception;

    /**
     * Best-effort unblocks and releases the native event source, invoked by {@link #doStop()}. May be a
     * no-op when the underlying call cannot be cancelled, in which case the daemon thread exits on its next
     * natural wakeup.
     */
    abstract void stopEventSource();
}
