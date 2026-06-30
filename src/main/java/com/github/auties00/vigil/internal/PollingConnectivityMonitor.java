package com.github.auties00.vigil.internal;

import com.github.auties00.vigil.ConnectivityState;

import java.net.NetworkInterface;
import java.net.SocketException;
import java.time.Duration;
import java.util.Objects;

/**
 * The portable fallback monitor: a daemon thread re-probes {@link NetworkInterface} on a fixed interval and
 * reports a change when the set of usable interfaces appears, disappears, or loses its addresses.
 *
 * <p>This is what {@link Monitors} selects on every platform without an event-driven native backend
 * (Android, iOS, the BSDs, an unknown operating system) and whenever a native backend fails to initialise.
 * It is not event-driven, so it detects a change only on the next poll; the interval trades detection
 * latency against wakeups.
 *
 * @implNote The host is considered online when some interface is up, is not loopback, and carries at least
 * one non-loopback address. A probe that throws {@link SocketException} leaves the state unchanged rather
 * than reporting a spurious transition.
 */
final class PollingConnectivityMonitor extends BaseConnectivityMonitor {
    /**
     * The re-probe interval.
     */
    private final Duration interval;

    /**
     * The poll thread, or {@code null} before {@link #doStart()}.
     */
    private volatile Thread poller;

    /**
     * Constructs a polling monitor with the given re-probe interval.
     *
     * @param interval the re-probe interval; must be positive
     * @throws NullPointerException     if {@code interval} is {@code null}
     * @throws IllegalArgumentException if {@code interval} is zero or negative
     */
    PollingConnectivityMonitor(Duration interval) {
        Objects.requireNonNull(interval, "interval cannot be null");
        if (interval.isZero() || interval.isNegative()) {
            throw new IllegalArgumentException("interval must be positive, got " + interval);
        }
        this.interval = interval;
    }

    @Override
    public boolean isEventDriven() {
        return false;
    }

    @Override
    void doStart() {
        poller = Thread.ofPlatform()
                .name("vigil-poller")
                .daemon(true)
                .start(this::pollLoop);
    }

    @Override
    void doStop() {
        var current = poller;
        if (current != null) {
            current.interrupt();
        }
    }

    /**
     * Probes once, then re-probes every {@link #interval} until closed or interrupted.
     */
    private void pollLoop() {
        update();
        var millis = interval.toMillis();
        while (!isClosed()) {
            try {
                Thread.sleep(millis);
            } catch (InterruptedException interrupted) {
                return;
            }
            if (isClosed()) {
                return;
            }
            update();
        }
    }

    /**
     * Probes connectivity and records it, leaving the state unchanged on a probe error.
     */
    private void update() {
        var probed = probe();
        if (probed != null) {
            setState(probed);
        }
    }

    /**
     * Reads the current connectivity from the interface table.
     *
     * @return {@link ConnectivityState#ONLINE} or {@link ConnectivityState#OFFLINE}, or {@code null} when the
     *         interface table could not be read
     */
    private static ConnectivityState probe() {
        try {
            var interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) {
                return null;
            }
            while (interfaces.hasMoreElements()) {
                var networkInterface = interfaces.nextElement();
                if (!networkInterface.isUp() || networkInterface.isLoopback()) {
                    continue;
                }
                var addresses = networkInterface.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    if (!addresses.nextElement().isLoopbackAddress()) {
                        return ConnectivityState.ONLINE;
                    }
                }
            }
            return ConnectivityState.OFFLINE;
        } catch (SocketException exception) {
            return null;
        }
    }
}
