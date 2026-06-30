package com.github.auties00.vigil;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises the public surface. The transition-detection tests are deterministic; the lifecycle tests are a
 * platform-agnostic smoke check that holds whether the host selects a native backend or the polling fallback.
 */
class ConnectivityMonitorTest {
    @Nested
    @DisplayName("ConnectivityEvent transition helpers")
    class Events {
        @Test
        @DisplayName("wentOnline is true only on a transition into ONLINE")
        void wentOnline() {
            var event = new ConnectivityEvent(ConnectivityState.OFFLINE, ConnectivityState.ONLINE, Instant.now());
            assertTrue(event.online());
            assertTrue(event.wentOnline());
            assertFalse(event.wentOffline());
        }

        @Test
        @DisplayName("wentOffline is true only on a transition into OFFLINE")
        void wentOffline() {
            var event = new ConnectivityEvent(ConnectivityState.ONLINE, ConnectivityState.OFFLINE, Instant.now());
            assertFalse(event.online());
            assertFalse(event.wentOnline());
            assertTrue(event.wentOffline());
        }

        @Test
        @DisplayName("the initial transition out of UNKNOWN counts as going online")
        void fromUnknown() {
            var event = new ConnectivityEvent(ConnectivityState.UNKNOWN, ConnectivityState.ONLINE, Instant.now());
            assertTrue(event.wentOnline());
        }

        @Test
        @DisplayName("rejects null components")
        void rejectsNull() {
            assertThrows(NullPointerException.class,
                    () -> new ConnectivityEvent(null, ConnectivityState.ONLINE, Instant.now()));
            assertThrows(NullPointerException.class,
                    () -> new ConnectivityEvent(ConnectivityState.ONLINE, null, Instant.now()));
            assertThrows(NullPointerException.class,
                    () -> new ConnectivityEvent(ConnectivityState.ONLINE, ConnectivityState.OFFLINE, null));
        }
    }

    @Nested
    @DisplayName("create() argument validation")
    class Factory {
        @Test
        @DisplayName("rejects a null interval")
        void nullInterval() {
            assertThrows(NullPointerException.class, () -> ConnectivityMonitor.create(null));
        }

        @Test
        @DisplayName("rejects a non-positive interval")
        void nonPositiveInterval() {
            assertThrows(IllegalArgumentException.class, () -> ConnectivityMonitor.create(Duration.ZERO));
            assertThrows(IllegalArgumentException.class, () -> ConnectivityMonitor.create(Duration.ofSeconds(-1)));
        }

        @Test
        @DisplayName("returns a non-null monitor")
        void returnsMonitor() {
            try (var monitor = ConnectivityMonitor.create()) {
                assertNotNull(monitor);
                assertNotNull(monitor.state());
            }
        }
    }

    @Nested
    @DisplayName("monitor lifecycle")
    class Lifecycle {
        @Test
        @DisplayName("starts, reports a state, and stops cleanly")
        void startAndStop() throws InterruptedException {
            try (var monitor = ConnectivityMonitor.create(Duration.ofMillis(200))) {
                monitor.addListener(event -> { /* must not throw */ });
                assertSame(monitor, monitor.start());
                // Give the initial probe a moment to run, then assert a concrete state was observed.
                monitor.awaitOnline(Duration.ofSeconds(2));
                assertNotNull(monitor.state());
                assertSame(monitor.isOnline(), monitor.state() == ConnectivityState.ONLINE);
            }
        }

        @Test
        @DisplayName("start and close are idempotent")
        void idempotent() {
            var monitor = ConnectivityMonitor.create();
            assertSame(monitor, monitor.start());
            assertSame(monitor, monitor.start());
            assertDoesNotThrow(monitor::close);
            assertDoesNotThrow(monitor::close);
        }

        @Test
        @DisplayName("awaitOnline with a timeout never hangs and returns a boolean")
        void boundedAwaitDoesNotHang() throws InterruptedException {
            try (var monitor = ConnectivityMonitor.create(Duration.ofMillis(200))) {
                monitor.start();
                // Whatever the host's connectivity, this must return within the timeout.
                assertDoesNotThrow(() -> monitor.awaitOnline(Duration.ofMillis(500)));
            }
        }
    }
}
