package com.github.auties00.vigil.internal;

import com.github.auties00.vigil.internal.bindings.macos.SCReachability;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Event-driven macOS backend, using {@code SCNetworkReachability} from the SystemConfiguration framework
 * through the jextract-generated {@link SCReachability} binding.
 *
 * <p>The event thread creates a reachability reference for the default route ({@code 0.0.0.0}), registers a
 * callback through a Foreign Function and Memory upcall stub, schedules it on the thread's CoreFoundation run
 * loop, and runs the loop. The framework then invokes the callback on every reachability change; the host is
 * online when the reachable flag is set and the connection-required flag is not.
 *
 * @implNote This is genuinely event-driven: it does not poll. The callback is only ever invoked by the run
 * loop on the event thread. {@link #stopEventSource()} calls {@code CFRunLoopStop} to unblock
 * {@code CFRunLoopRun}. An initial {@code SCNetworkReachabilityGetFlags} probe seeds the state because the
 * callback only fires on subsequent changes. The downcall handles are resolved eagerly in the constructor so
 * a framework-load failure surfaces to {@link Monitors}, which then falls back to polling.
 */
final class MacosConnectivityMonitor extends NativeConnectivityMonitor {
    private static final String CORE_FOUNDATION =
            "/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation";
    private static final String SYSTEM_CONFIGURATION =
            "/System/Library/Frameworks/SystemConfiguration.framework/SystemConfiguration";

    private static final byte AF_INET = 2;
    private static final long SOCKADDR_IN_SIZE = 16;

    private static final int FLAG_REACHABLE = 0x2;
    private static final int FLAG_CONNECTION_REQUIRED = 0x4;

    /**
     * C signature of {@code SCNetworkReachabilityCallBack}:
     * {@code void (*)(SCNetworkReachabilityRef, SCNetworkReachabilityFlags, void *)}.
     */
    private static final FunctionDescriptor CALLBACK_DESCRIPTOR =
            FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS);

    /**
     * Handle to {@link #onReachabilityChanged(MemorySegment, int, MemorySegment)}, bound per instance to
     * build the upcall stub.
     */
    private static final MethodHandle CALLBACK_HANDLE;

    static {
        try {
            CALLBACK_HANDLE = MethodHandles.lookup().findVirtual(
                    MacosConnectivityMonitor.class,
                    "onReachabilityChanged",
                    MethodType.methodType(void.class, MemorySegment.class, int.class, MemorySegment.class));
        } catch (ReflectiveOperationException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    /**
     * The run loop running the reachability callback, or {@code null} when the loop is not running; written
     * by the event thread and read by {@link #stopEventSource()}.
     */
    private volatile MemorySegment runLoop;

    /**
     * Constructs the monitor, loading the required frameworks and resolving the downcall handles.
     *
     * @throws UnsatisfiedLinkError if a framework or symbol cannot be resolved on this host
     */
    MacosConnectivityMonitor() {
        super("vigil-monitor-macos");
        System.load(CORE_FOUNDATION);
        System.load(SYSTEM_CONFIGURATION);
        SCReachability.SCNetworkReachabilityCreateWithAddress$handle();
        SCReachability.SCNetworkReachabilityGetFlags$handle();
        SCReachability.SCNetworkReachabilitySetCallback$handle();
        SCReachability.SCNetworkReachabilityScheduleWithRunLoop$handle();
        SCReachability.SCNetworkReachabilityUnscheduleFromRunLoop$handle();
        SCReachability.CFRunLoopGetCurrent$handle();
        SCReachability.CFRunLoopRun$handle();
        SCReachability.CFRunLoopStop$handle();
        SCReachability.CFRelease$handle();
    }

    @Override
    void runEventLoop() throws IOException {
        try (var arena = Arena.ofConfined()) {
            var sockaddr = arena.allocate(SOCKADDR_IN_SIZE);
            sockaddr.set(ValueLayout.JAVA_BYTE, 0, (byte) SOCKADDR_IN_SIZE);
            sockaddr.set(ValueLayout.JAVA_BYTE, 1, AF_INET);
            var reachability = SCReachability.SCNetworkReachabilityCreateWithAddress(MemorySegment.NULL, sockaddr);
            if (reachability.address() == 0) {
                throw new IOException("SCNetworkReachabilityCreateWithAddress returned null");
            }
            try {
                var callback = Linker.nativeLinker().upcallStub(CALLBACK_HANDLE.bindTo(this), CALLBACK_DESCRIPTOR, arena);
                if (SCReachability.SCNetworkReachabilitySetCallback(reachability, callback, MemorySegment.NULL) == 0) {
                    throw new IOException("SCNetworkReachabilitySetCallback failed");
                }
                var loop = SCReachability.CFRunLoopGetCurrent();
                var mode = SCReachability.kCFRunLoopDefaultMode();
                if (SCReachability.SCNetworkReachabilityScheduleWithRunLoop(reachability, loop, mode) == 0) {
                    throw new IOException("SCNetworkReachabilityScheduleWithRunLoop failed");
                }
                runLoop = loop;
                // Seed the initial state: the callback only fires on later changes.
                setOnline(probe(reachability, arena));
                if (!isClosed()) {
                    SCReachability.CFRunLoopRun();
                }
                SCReachability.SCNetworkReachabilityUnscheduleFromRunLoop(reachability, loop, mode);
            } finally {
                runLoop = null;
                SCReachability.CFRelease(reachability);
            }
        }
    }

    @Override
    void stopEventSource() {
        var loop = runLoop;
        if (loop != null) {
            SCReachability.CFRunLoopStop(loop);
        }
    }

    /**
     * Reachability callback invoked by the run loop on every change; updates the online state from the
     * supplied flags.
     *
     * @param target the reachability reference (unused)
     * @param flags  the current {@code SCNetworkReachabilityFlags}
     * @param info   the caller context (unused)
     */
    private void onReachabilityChanged(MemorySegment target, int flags, MemorySegment info) {
        setOnline((flags & FLAG_REACHABLE) != 0 && (flags & FLAG_CONNECTION_REQUIRED) == 0);
    }

    /**
     * Reads the current reachability flags for the initial state seed.
     *
     * @param reachability the reachability reference
     * @param arena        the confined arena for the flags out-parameter
     * @return {@code true} if reachable without a required connection, or if the query fails (assumed online
     *         so a waiter is never wedged)
     */
    private boolean probe(MemorySegment reachability, Arena arena) {
        var flags = arena.allocate(ValueLayout.JAVA_INT);
        var ok = SCReachability.SCNetworkReachabilityGetFlags(reachability, flags);
        if (ok == 0) {
            return true;
        }
        var value = flags.get(ValueLayout.JAVA_INT, 0);
        return (value & FLAG_REACHABLE) != 0 && (value & FLAG_CONNECTION_REQUIRED) == 0;
    }
}
