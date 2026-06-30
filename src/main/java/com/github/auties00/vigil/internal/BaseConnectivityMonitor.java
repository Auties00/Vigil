package com.github.auties00.vigil.internal;

import com.github.auties00.vigil.ConnectivityEvent;
import com.github.auties00.vigil.ConnectivityListener;
import com.github.auties00.vigil.ConnectivityMonitor;
import com.github.auties00.vigil.ConnectivityState;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shared base for every {@link ConnectivityMonitor}, holding the state machine, the listener registry, the
 * {@code awaitOnline} parking logic, and the single-threaded dispatch of events.
 *
 * <p>A subclass supplies only how connectivity is observed: {@link #doStart()} opens its event source and
 * {@link #doStop()} tears it down. Whenever the source reports a change the subclass calls
 * {@link #setOnline(boolean)} (or {@link #setState(ConnectivityState)}), and this class takes care of edge
 * detection, waking {@code awaitOnline} waiters, and handing the {@link ConnectivityEvent} to listeners on
 * the dispatch thread so a slow listener never stalls the event source.
 */
abstract class BaseConnectivityMonitor implements ConnectivityMonitor {
    private static final System.Logger LOGGER = System.getLogger(BaseConnectivityMonitor.class.getName());

    /**
     * Registered listeners, copy-on-write so dispatch iterates without locking.
     */
    private final List<ConnectivityListener> listeners = new CopyOnWriteArrayList<>();

    /**
     * Monitor guarding {@link #state} and backing {@code awaitOnline}.
     */
    private final Object lock = new Object();

    /**
     * Set once {@link #start()} has run, so a second start is a no-op.
     */
    private final AtomicBoolean started = new AtomicBoolean();

    /**
     * Set once {@link #close()} has run, so a second close is a no-op and waiters can stop.
     */
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * The latest observed state; starts {@link ConnectivityState#UNKNOWN} until the first probe.
     */
    private volatile ConnectivityState state = ConnectivityState.UNKNOWN;

    /**
     * The single-threaded listener dispatcher, created by {@link #start()}.
     */
    private volatile ExecutorService dispatcher;

    /**
     * Constructs the base monitor.
     */
    BaseConnectivityMonitor() {
    }

    @Override
    public final ConnectivityState state() {
        return state;
    }

    @Override
    public final void addListener(ConnectivityListener listener) {
        listeners.add(Objects.requireNonNull(listener, "listener cannot be null"));
    }

    @Override
    public final void removeListener(ConnectivityListener listener) {
        listeners.remove(listener);
    }

    @Override
    public final void awaitOnline() throws InterruptedException {
        synchronized (lock) {
            while (state != ConnectivityState.ONLINE) {
                if (closed.get()) {
                    throw new InterruptedException("Connectivity monitor closed");
                }
                lock.wait();
            }
        }
    }

    @Override
    public final boolean awaitOnline(Duration timeout) throws InterruptedException {
        Objects.requireNonNull(timeout, "timeout cannot be null");
        var deadline = System.nanoTime() + timeout.toNanos();
        synchronized (lock) {
            while (state != ConnectivityState.ONLINE && !closed.get()) {
                var remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    break;
                }
                lock.wait(remaining / 1_000_000L, (int) (remaining % 1_000_000L));
            }
            return state == ConnectivityState.ONLINE;
        }
    }

    @Override
    public final ConnectivityMonitor start() {
        if (!started.compareAndSet(false, true)) {
            return this;
        }
        dispatcher = Executors.newSingleThreadExecutor(runnable -> {
            var thread = new Thread(runnable, "vigil-dispatcher");
            thread.setDaemon(true);
            return thread;
        });
        doStart();
        return this;
    }

    @Override
    public final void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        synchronized (lock) {
            lock.notifyAll();
        }
        try {
            doStop();
        } catch (Throwable throwable) {
            LOGGER.log(System.Logger.Level.DEBUG, "Error while stopping connectivity monitor", throwable);
        }
        var current = dispatcher;
        if (current != null) {
            current.shutdown();
        }
    }

    /**
     * Returns whether {@link #close()} has been called.
     *
     * @return {@code true} once closed; the event loops poll this to exit
     */
    final boolean isClosed() {
        return closed.get();
    }

    /**
     * Records a freshly probed boolean connectivity reading.
     *
     * @param online {@code true} for {@link ConnectivityState#ONLINE}, {@code false} for
     *               {@link ConnectivityState#OFFLINE}
     */
    final void setOnline(boolean online) {
        setState(online ? ConnectivityState.ONLINE : ConnectivityState.OFFLINE);
    }

    /**
     * Records a freshly probed state, waking {@code awaitOnline} waiters and dispatching a
     * {@link ConnectivityEvent} when the state actually changes.
     *
     * @param next the freshly probed state; must not be {@code null}
     */
    final void setState(ConnectivityState next) {
        Objects.requireNonNull(next, "next cannot be null");
        ConnectivityState previous;
        synchronized (lock) {
            previous = state;
            if (previous == next) {
                return;
            }
            state = next;
            lock.notifyAll();
        }
        dispatch(new ConnectivityEvent(previous, next, Instant.now()));
    }

    /**
     * Hands an event to the dispatch thread, which runs every listener in turn.
     *
     * @param event the transition to deliver
     */
    private void dispatch(ConnectivityEvent event) {
        var current = dispatcher;
        if (current == null || current.isShutdown()) {
            return;
        }
        try {
            current.execute(() -> {
                for (var listener : listeners) {
                    try {
                        listener.onConnectivityChanged(event);
                    } catch (Throwable throwable) {
                        LOGGER.log(System.Logger.Level.WARNING, "Connectivity listener threw", throwable);
                    }
                }
            });
        } catch (RejectedExecutionException ignored) {
            // The monitor is closing; drop the event.
        }
    }

    /**
     * Opens the connectivity event source. Invoked once, by {@link #start()}.
     */
    abstract void doStart();

    /**
     * Tears down the connectivity event source. Invoked once, by {@link #close()}.
     */
    abstract void doStop();
}
