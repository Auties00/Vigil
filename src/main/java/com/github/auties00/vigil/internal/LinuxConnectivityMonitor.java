package com.github.auties00.vigil.internal;

import com.github.auties00.vigil.internal.bindings.linux.Netlink;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

/**
 * Event-driven Linux backend, using a {@code NETLINK_ROUTE} socket and {@code getifaddrs} through the
 * jextract-generated {@link Netlink} binding.
 *
 * <p>The event thread blocks in {@code recv} on a netlink route socket subscribed to the link and address
 * change groups; every kernel message (a link going up or down, an address added or removed) wakes it, after
 * which it re-evaluates connectivity with {@code getifaddrs}. The host is online when some interface is up
 * and running, is not loopback, and carries a non-loopback IPv4 or IPv6 address. All calls go through libc,
 * so no extra shared library is loaded.
 *
 * @implNote {@link #stopEventSource()} closes the netlink descriptor to unblock the {@code recv}, so a close
 * returns promptly. The downcall handles are resolved eagerly in the constructor so an unexpected libc
 * mismatch surfaces to {@link Monitors}, which then falls back to polling.
 */
final class LinuxConnectivityMonitor extends NativeConnectivityMonitor {
    private static final int AF_NETLINK = 16;
    private static final int SOCK_RAW = 3;
    private static final int NETLINK_ROUTE = 0;

    /**
     * {@code RTMGRP_LINK | RTMGRP_IPV4_IFADDR | RTMGRP_IPV6_IFADDR}.
     */
    private static final int RTMGRP_MASK = 0x1 | 0x10 | 0x100;

    private static final long SOCKADDR_NL_SIZE = 12;
    private static final long NL_GROUPS_OFFSET = 8;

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

    private static final int AF_INET = 2;
    private static final int AF_INET6 = 10;

    /**
     * Bytes drained per netlink {@code recv}; messages are only a change signal.
     */
    private static final long RECV_BUFFER_SIZE = 8192;

    /**
     * The open netlink descriptor, or {@code -1} when none; written by the event thread and read by
     * {@link #stopEventSource()}.
     */
    private volatile int netlinkFd = -1;

    /**
     * Constructs the monitor, resolving the libc downcall handles.
     *
     * @throws UnsatisfiedLinkError if any required libc symbol cannot be resolved
     */
    LinuxConnectivityMonitor() {
        super("vigil-monitor-linux");
        Netlink.socket$handle();
        Netlink.bind$handle();
        Netlink.recv$handle();
        Netlink.close$handle();
        Netlink.getifaddrs$handle();
        Netlink.freeifaddrs$handle();
    }

    @Override
    void runEventLoop() throws IOException {
        try (var arena = Arena.ofConfined()) {
            var fd = Netlink.socket(AF_NETLINK, SOCK_RAW, NETLINK_ROUTE);
            if (fd < 0) {
                throw new IOException("netlink socket() failed");
            }
            netlinkFd = fd;
            try {
                var addr = arena.allocate(SOCKADDR_NL_SIZE);
                addr.set(ValueLayout.JAVA_SHORT, 0, (short) AF_NETLINK);
                addr.set(ValueLayout.JAVA_INT, NL_GROUPS_OFFSET, RTMGRP_MASK);
                if (Netlink.bind(fd, addr, (int) SOCKADDR_NL_SIZE) < 0) {
                    throw new IOException("netlink bind() failed");
                }
                setOnline(queryOnline(arena));
                var buffer = arena.allocate(RECV_BUFFER_SIZE);
                while (!isClosed()) {
                    var read = Netlink.recv(fd, buffer, RECV_BUFFER_SIZE, 0);
                    if (isClosed() || read < 0) {
                        break;
                    }
                    setOnline(queryOnline(arena));
                }
            } finally {
                netlinkFd = -1;
                Netlink.close(fd);
            }
        }
    }

    @Override
    void stopEventSource() {
        var fd = netlinkFd;
        if (fd >= 0) {
            Netlink.close(fd);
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
        if (Netlink.getifaddrs(listPointer) != 0) {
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
                    var family = address.reinterpret(2).get(ValueLayout.JAVA_SHORT, 0) & 0xFFFF;
                    if (family == AF_INET || family == AF_INET6) {
                        return true;
                    }
                }
                node = next;
            }
            return false;
        } finally {
            if (head.address() != 0) {
                Netlink.freeifaddrs(head);
            }
        }
    }
}
