package com.github.auties00.vigil.internal;

import com.github.auties00.vigil.internal.bindings.bsd.RouteSocket;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Locale;

/**
 * Event-driven backend for the BSDs (FreeBSD, OpenBSD, NetBSD, DragonFly), using a {@code PF_ROUTE} routing
 * socket and {@code getifaddrs} through the jextract-generated {@link RouteSocket} binding.
 *
 * <p>The event thread blocks in {@code read} on a {@code PF_ROUTE} routing socket; the kernel delivers a
 * routing message on every link or address change (a route added or removed, an interface going up or down,
 * an address assigned or withdrawn), and each message wakes the thread, after which it re-evaluates
 * connectivity with {@code getifaddrs}. The host is online when some interface is up and running, is not
 * loopback, and carries a non-loopback IPv4 or IPv6 address. All calls go through libc, so no extra shared
 * library is loaded. Unlike a netlink socket, a routing socket receives every message by default and needs
 * no {@code bind}.
 *
 * @implNote {@link #stopEventSource()} closes the routing descriptor to unblock the {@code read}, so a close
 * returns promptly. Two BSD-specific layout quirks separate this from {@link LinuxConnectivityMonitor}: a
 * {@code struct sockaddr} begins with a one-byte {@code sa_len}, so the address family is the byte at offset
 * one rather than a two-byte word at offset zero; and {@code AF_INET6} is not a shared constant, so it is
 * resolved per operating system in the constructor (28 on FreeBSD and DragonFly, 24 on OpenBSD and NetBSD).
 * The downcall handles are resolved eagerly in the constructor so an unexpected libc mismatch surfaces to
 * {@link Monitors}, which then falls back to polling.
 */
final class BsdConnectivityMonitor extends NativeConnectivityMonitor {
    /**
     * {@code PF_ROUTE} protocol family; the same value (17) on every BSD and Darwin.
     */
    private static final int PF_ROUTE = 17;

    /**
     * {@code SOCK_RAW} socket type.
     */
    private static final int SOCK_RAW = 3;

    /**
     * Size of {@code struct ifaddrs} on an LP64 target.
     */
    private static final long IFADDRS_SIZE = 56;
    private static final long IFA_NEXT_OFFSET = 0;
    private static final long IFA_FLAGS_OFFSET = 16;
    private static final long IFA_ADDR_OFFSET = 24;

    private static final int IFF_UP = 0x1;
    private static final int IFF_RUNNING = 0x40;
    private static final int IFF_LOOPBACK = 0x8;

    /**
     * Offset of {@code sa_family} within {@code struct sockaddr} on the BSDs: it follows the one-byte
     * {@code sa_len}, so it is the byte at offset one (not a two-byte word at offset zero as on Linux).
     */
    private static final long SA_FAMILY_OFFSET = 1;

    /**
     * {@code AF_INET}; the same value (2) on every BSD.
     */
    private static final int AF_INET = 2;

    /**
     * Bytes drained per routing-socket {@code read}; messages are only a change signal.
     */
    private static final long READ_BUFFER_SIZE = 8192;

    /**
     * {@code AF_INET6}, resolved per operating system because it is not a shared constant across the BSDs.
     */
    private final int afInet6;

    /**
     * The open routing descriptor, or {@code -1} when none; written by the event thread and read by
     * {@link #stopEventSource()}.
     */
    private volatile int routeFd = -1;

    /**
     * Constructs the monitor, resolving the per-OS {@code AF_INET6} value and the libc downcall handles.
     *
     * @throws UnsatisfiedLinkError if any required libc symbol cannot be resolved
     */
    BsdConnectivityMonitor() {
        super("vigil-monitor-bsd");
        var os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        afInet6 = (os.contains("openbsd") || os.contains("netbsd")) ? 24 : 28;
        RouteSocket.socket$handle();
        RouteSocket.read$handle();
        RouteSocket.close$handle();
        RouteSocket.getifaddrs$handle();
        RouteSocket.freeifaddrs$handle();
    }

    @Override
    void runEventLoop() throws IOException {
        try (var arena = Arena.ofConfined()) {
            var fd = RouteSocket.socket(PF_ROUTE, SOCK_RAW, 0);
            if (fd < 0) {
                throw new IOException("PF_ROUTE socket() failed");
            }
            routeFd = fd;
            try {
                setOnline(queryOnline(arena));
                var buffer = arena.allocate(READ_BUFFER_SIZE);
                while (!isClosed()) {
                    var read = RouteSocket.read(fd, buffer, READ_BUFFER_SIZE);
                    if (isClosed() || read < 0) {
                        break;
                    }
                    setOnline(queryOnline(arena));
                }
            } finally {
                routeFd = -1;
                RouteSocket.close(fd);
            }
        }
    }

    @Override
    void stopEventSource() {
        var fd = routeFd;
        if (fd >= 0) {
            RouteSocket.close(fd);
        }
    }

    /**
     * Walks the interface list and decides whether the host is online.
     *
     * @param arena the confined arena for the out-pointer
     * @return {@code true} if a usable interface address is present, or if the query fails (assumed online so
     *         a waiter is never wedged)
     */
    private boolean queryOnline(Arena arena) {
        var listPointer = arena.allocate(ValueLayout.ADDRESS);
        if (RouteSocket.getifaddrs(listPointer) != 0) {
            return true;
        }
        var head = listPointer.get(ValueLayout.ADDRESS, 0);
        try {
            var node = head;
            while (node.address() != 0) {
                var entry = node.reinterpret(IFADDRS_SIZE);
                var flags = entry.get(ValueLayout.JAVA_INT, IFA_FLAGS_OFFSET);
                var address = entry.get(ValueLayout.ADDRESS, IFA_ADDR_OFFSET);
                var next = entry.get(ValueLayout.ADDRESS, IFA_NEXT_OFFSET);
                if ((flags & IFF_LOOPBACK) == 0
                        && (flags & (IFF_UP | IFF_RUNNING)) == (IFF_UP | IFF_RUNNING)
                        && address.address() != 0) {
                    var family = address.reinterpret(2).get(ValueLayout.JAVA_BYTE, SA_FAMILY_OFFSET) & 0xFF;
                    if (family == AF_INET || family == afInet6) {
                        return true;
                    }
                }
                node = next;
            }
            return false;
        } finally {
            if (head.address() != 0) {
                RouteSocket.freeifaddrs(head);
            }
        }
    }
}
