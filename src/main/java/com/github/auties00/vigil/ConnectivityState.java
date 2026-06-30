package com.github.auties00.vigil;

/**
 * The connectivity of the host as observed by a {@link ConnectivityMonitor}.
 *
 * <p>"Online" means operating-system-level reachability, not a confirmed route to any particular server:
 * the native backends read the OS connectivity signal (a reachability flag or a connectivity-level hint),
 * and the polling fallback looks for a non-loopback interface that is up and carries a usable address. A
 * monitor that reports {@link #ONLINE} while a given host is unreachable simply lets the caller's own
 * connection attempt fail; the attempt remains the source of truth.
 */
public enum ConnectivityState {
    /**
     * The host appears to have network connectivity.
     */
    ONLINE,

    /**
     * The host appears to have no network connectivity.
     */
    OFFLINE,

    /**
     * Connectivity could not be determined: the state before the monitor's first probe, or after a query
     * that failed.
     */
    UNKNOWN
}
