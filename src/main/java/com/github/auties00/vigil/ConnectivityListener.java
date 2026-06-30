package com.github.auties00.vigil;

/**
 * A callback notified whenever a {@link ConnectivityMonitor} observes a connectivity transition.
 *
 * <p>Listeners are invoked on a single dedicated dispatch thread, in registration order, one event at a
 * time. A listener should return promptly: it does not block the operating-system event source (that runs
 * on its own thread), but a slow listener delays delivery of later events to every listener. An exception
 * thrown by a listener is logged and swallowed so it cannot stop the dispatch thread.
 */
@FunctionalInterface
public interface ConnectivityListener {
    /**
     * Handles a connectivity transition.
     *
     * @param event the transition that occurred; never {@code null}
     */
    void onConnectivityChanged(ConnectivityEvent event);
}
