package com.github.auties00.vigil.internal;

import com.github.auties00.vigil.ConnectivityMonitor;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;

/**
 * Selects the {@link ConnectivityMonitor} implementation for the running platform. This is the single entry
 * point the public {@code ConnectivityMonitor.create(...)} factory methods delegate to.
 *
 * <p>An event-driven native backend is chosen on Windows, Linux, macOS and the BSDs. Every other platform,
 * and any host where a native backend cannot be initialised (a missing system library, an unresolved symbol,
 * an unavailable Foreign Function and Memory runtime), degrades to the {@link PollingConnectivityMonitor}.
 * Android and iOS are routed straight to polling because their native event APIs are unavailable or
 * sandboxed.
 *
 * <p>Only the chosen backend class is referenced from its branch, so a backend that links against another
 * platform's system symbols is never loaded on the wrong operating system.
 */
public final class Monitors {
    private static final System.Logger LOGGER = System.getLogger(Monitors.class.getName());

    /**
     * Prevents instantiation of this static factory.
     */
    private Monitors() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns an un-started monitor appropriate for the current platform.
     *
     * @param pollingInterval the re-probe interval for the polling fallback; must be positive
     * @return a new monitor; never {@code null}
     * @throws NullPointerException     if {@code pollingInterval} is {@code null}
     * @throws IllegalArgumentException if {@code pollingInterval} is zero or negative
     */
    public static ConnectivityMonitor systemDefault(Duration pollingInterval) {
        Objects.requireNonNull(pollingInterval, "pollingInterval cannot be null");
        if (pollingInterval.isZero() || pollingInterval.isNegative()) {
            throw new IllegalArgumentException("pollingInterval must be positive, got " + pollingInterval);
        }
        if (!isMobile()) {
            try {
                var monitor = createNative();
                if (monitor != null) {
                    return monitor;
                }
            } catch (Throwable throwable) {
                LOGGER.log(System.Logger.Level.INFO,
                        "Native connectivity monitor unavailable; falling back to polling", throwable);
            }
        }
        return new PollingConnectivityMonitor(pollingInterval);
    }

    /**
     * Constructs the native monitor for the current operating system, or returns {@code null} when there is
     * no native backend for it.
     *
     * @return the native monitor, or {@code null}
     */
    private static NativeConnectivityMonitor createNative() {
        var os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return new WindowsConnectivityMonitor();
        }
        if (os.contains("mac") || os.contains("darwin")) {
            return new MacosConnectivityMonitor();
        }
        if (os.contains("nux") || os.contains("nix")) {
            return new LinuxConnectivityMonitor();
        }
        if (os.contains("bsd") || os.contains("dragonfly")) {
            return new BsdConnectivityMonitor();
        }
        return null;
    }

    /**
     * Returns whether the host is a mobile platform that should use the polling fallback unconditionally.
     *
     * @return {@code true} on Android (Dalvik/ART) or an iOS-family runtime
     */
    private static boolean isMobile() {
        var vm = System.getProperty("java.vm.name", "").toLowerCase(Locale.ROOT);
        var vendor = System.getProperty("java.vendor", "").toLowerCase(Locale.ROOT);
        var os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        return vm.contains("dalvik")
                || vendor.contains("android")
                || os.contains("ios")
                || os.contains("iphone")
                || os.contains("ipad");
    }
}
