package com.github.auties00.vigil;

import java.time.Instant;
import java.util.Objects;

/**
 * A single connectivity transition delivered to a {@link ConnectivityListener}.
 *
 * <p>An event is produced only when the observed {@link ConnectivityState} actually changes, so
 * {@link #previous()} and {@link #current()} are never equal. The first event of a monitor's life
 * transitions away from {@link ConnectivityState#UNKNOWN} as the initial probe completes.
 *
 * @param previous  the state the monitor held before this transition
 * @param current   the state the monitor holds after this transition
 * @param timestamp the wall-clock instant the transition was observed
 */
public record ConnectivityEvent(ConnectivityState previous, ConnectivityState current, Instant timestamp) {
    /**
     * Canonical constructor validating that no component is {@code null}.
     *
     * @throws NullPointerException if any argument is {@code null}
     */
    public ConnectivityEvent {
        Objects.requireNonNull(previous, "previous cannot be null");
        Objects.requireNonNull(current, "current cannot be null");
        Objects.requireNonNull(timestamp, "timestamp cannot be null");
    }

    /**
     * Returns whether the host is online after this transition.
     *
     * @return {@code true} if {@link #current()} is {@link ConnectivityState#ONLINE}
     */
    public boolean online() {
        return current == ConnectivityState.ONLINE;
    }

    /**
     * Returns whether this transition brought the host online.
     *
     * @return {@code true} if it moved into {@link ConnectivityState#ONLINE} from any other state
     */
    public boolean wentOnline() {
        return current == ConnectivityState.ONLINE && previous != ConnectivityState.ONLINE;
    }

    /**
     * Returns whether this transition took the host offline.
     *
     * @return {@code true} if it moved into {@link ConnectivityState#OFFLINE} from any other state
     */
    public boolean wentOffline() {
        return current == ConnectivityState.OFFLINE && previous != ConnectivityState.OFFLINE;
    }
}
