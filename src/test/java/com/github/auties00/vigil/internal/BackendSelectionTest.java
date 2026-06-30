package com.github.auties00.vigil.internal;

import com.github.auties00.vigil.ConnectivityMonitor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Asserts that {@link ConnectivityMonitor#create()} selects the backend we expect for the host operating
 * system. This lives in the {@code internal} package so it can reference the package-private backend classes
 * directly instead of matching on class-name strings.
 *
 * <p>Each platform test is gated to the operating system it covers, so on any given host exactly one of them
 * runs. Because the factory falls back to polling whenever a native backend cannot initialise, an assertion
 * that the native backend was chosen also proves the native backend actually came up on that platform — which
 * is exactly what the cross-platform CI matrix is there to verify.
 */
class BackendSelectionTest {
    @Test
    @EnabledOnOs(OS.WINDOWS)
    @DisplayName("Windows selects the native IP Helper backend")
    void windows() {
        try (var monitor = ConnectivityMonitor.create()) {
            assertInstanceOf(WindowsConnectivityMonitor.class, monitor);
            assertTrue(monitor.isEventDriven());
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    @DisplayName("Linux selects the native Netlink backend")
    void linux() {
        try (var monitor = ConnectivityMonitor.create()) {
            assertInstanceOf(LinuxConnectivityMonitor.class, monitor);
            assertTrue(monitor.isEventDriven());
        }
    }

    @Test
    @EnabledOnOs(OS.MAC)
    @DisplayName("macOS selects the native SCNetworkReachability backend")
    void macos() {
        try (var monitor = ConnectivityMonitor.create()) {
            assertInstanceOf(MacosConnectivityMonitor.class, monitor);
            assertTrue(monitor.isEventDriven());
        }
    }

    @Test
    @EnabledOnOs({OS.FREEBSD, OS.OPENBSD})
    @DisplayName("BSD selects the native PF_ROUTE backend")
    void bsd() {
        try (var monitor = ConnectivityMonitor.create()) {
            assertInstanceOf(BsdConnectivityMonitor.class, monitor);
            assertTrue(monitor.isEventDriven());
        }
    }

    @Test
    @DisplayName("the chosen backend's isEventDriven() agrees with its kind")
    void eventDrivenMatchesKind() {
        try (var monitor = ConnectivityMonitor.create()) {
            if (monitor instanceof PollingConnectivityMonitor) {
                assertFalse(monitor.isEventDriven());
            } else {
                assertInstanceOf(NativeConnectivityMonitor.class, monitor);
                assertTrue(monitor.isEventDriven());
            }
        }
    }
}
