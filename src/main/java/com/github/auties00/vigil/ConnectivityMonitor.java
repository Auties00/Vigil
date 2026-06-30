package com.github.auties00.vigil;

import com.github.auties00.vigil.internal.Monitors;

import java.time.Duration;

/**
 * Observes the host operating system's network connectivity and reports when it changes.
 *
 * <p>Obtain a monitor with {@link #create()}, register one or more {@link ConnectivityListener listeners},
 * then {@link #start()} it:
 * {@snippet :
 * try (var monitor = ConnectivityMonitor.create()) {
 *     monitor.addListener(event -> System.out.println("now " + event.current()));
 *     monitor.start();
 *     monitor.awaitOnline();      // block until the host is online
 *     // ... do work ...
 * }                               // close() stops the monitor and releases its resources
 * }
 *
 * <p>Register listeners before {@link #start()} to be sure of receiving the initial transition (the move
 * away from {@link ConnectivityState#UNKNOWN} produced by the first probe). {@link #state()} returns the
 * current snapshot at any time.
 *
 * <p>{@link #create()} selects an event-driven native backend on Windows, Linux and macOS, and a polling
 * backend on every other platform (Android, iOS, the BSDs, ...) or whenever a native backend cannot be
 * initialised. {@link #isEventDriven()} reports which kind was chosen.
 *
 * @implSpec Every method is safe to call from any thread. {@link #close()} is idempotent and wakes any
 * thread parked in {@link #awaitOnline()}.
 */
public interface ConnectivityMonitor extends AutoCloseable {
    /**
     * The default interval at which the polling fallback re-probes connectivity.
     */
    Duration DEFAULT_POLLING_INTERVAL = Duration.ofSeconds(5);

    /**
     * Returns an un-started monitor appropriate for the current platform, using
     * {@link #DEFAULT_POLLING_INTERVAL} for the polling fallback.
     *
     * @return a new monitor; never {@code null}
     */
    static ConnectivityMonitor create() {
        return Monitors.systemDefault(DEFAULT_POLLING_INTERVAL);
    }

    /**
     * Returns an un-started monitor appropriate for the current platform, using the given interval for the
     * polling fallback (the native backends are event-driven and ignore it).
     *
     * @param pollingInterval the re-probe interval for the polling fallback; must be positive
     * @return a new monitor; never {@code null}
     * @throws NullPointerException     if {@code pollingInterval} is {@code null}
     * @throws IllegalArgumentException if {@code pollingInterval} is zero or negative
     */
    static ConnectivityMonitor create(Duration pollingInterval) {
        return Monitors.systemDefault(pollingInterval);
    }

    /**
     * Starts observing connectivity, performing an initial probe and then watching for changes.
     *
     * <p>Idempotent: calling it again after the monitor has started has no effect.
     *
     * @return this monitor, for chaining
     */
    ConnectivityMonitor start();

    /**
     * Returns the most recently observed connectivity state.
     *
     * @return the current state; {@link ConnectivityState#UNKNOWN} before the first probe completes
     */
    ConnectivityState state();

    /**
     * Returns whether the host currently appears online.
     *
     * @return {@code true} if {@link #state()} is {@link ConnectivityState#ONLINE}
     */
    default boolean isOnline() {
        return state() == ConnectivityState.ONLINE;
    }

    /**
     * Registers a listener to be notified of every future connectivity transition.
     *
     * @param listener the listener to add; must not be {@code null}
     * @throws NullPointerException if {@code listener} is {@code null}
     */
    void addListener(ConnectivityListener listener);

    /**
     * Removes a previously registered listener.
     *
     * @param listener the listener to remove; a listener that was never registered is ignored
     */
    void removeListener(ConnectivityListener listener);

    /**
     * Blocks the calling thread until the host is online, returning immediately if it already is.
     *
     * @throws InterruptedException if the thread is interrupted while waiting, or if the monitor is closed
     *                              while waiting
     */
    void awaitOnline() throws InterruptedException;

    /**
     * Blocks the calling thread until the host is online or the timeout elapses.
     *
     * @param timeout the maximum time to wait; must not be {@code null}
     * @return {@code true} if the host was online when this method returned, {@code false} on timeout or if
     *         the monitor was closed
     * @throws InterruptedException if the thread is interrupted while waiting
     * @throws NullPointerException if {@code timeout} is {@code null}
     */
    boolean awaitOnline(Duration timeout) throws InterruptedException;

    /**
     * Returns whether this monitor is backed by an event-driven native operating-system API rather than by
     * the polling fallback.
     *
     * @return {@code true} for the Windows, Linux and macOS backends; {@code false} for polling
     */
    boolean isEventDriven();

    /**
     * Stops observing connectivity and releases all native and thread resources.
     *
     * <p>Idempotent. Wakes any thread parked in {@link #awaitOnline()}.
     */
    @Override
    void close();
}
