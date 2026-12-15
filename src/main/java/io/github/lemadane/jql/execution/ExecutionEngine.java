package io.github.lemadane.jql.execution;

import io.github.lemadane.jql.JqlConfig;
import io.github.lemadane.jql.exception.JqlException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Owns virtual tasks and bounds active database scopes independently of threads. */
public final class ExecutionEngine implements AutoCloseable {
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final Semaphore permits;
    private final JqlConfig config;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final ConcurrentMap<Thread, java.sql.Statement> statements = new ConcurrentHashMap<>();
    private final ThreadLocal<Boolean> inScope = ThreadLocal.withInitial(() -> false);
    /** Creates ExecutionEngine with the supplied configuration or immutable values. */
    public ExecutionEngine(JqlConfig config) {
        this.config = config;
        permits = new Semaphore(config.maxConcurrency(), true);
    }
    /** Runs one owned database scope. Cancellation waits for cleanup before returning. */
    public <T> T run(Callable<T> task) {
        if (closed.get()) throw new IllegalStateException("Jql is closed");
        if (inScope.get()) return invoke(task);
        if (Thread.currentThread().isVirtual())
            return scoped(task);
        var worker = new java.util.concurrent.atomic.AtomicReference<Thread>();
        var interrupted = new AtomicBoolean();
        Future<T> future = executor.submit(() -> {
            worker.set(Thread.currentThread());
            if (interrupted.get()) Thread.currentThread().interrupt();
            return scoped(task);
        });
        boolean restore = false;
        try {
            for (;;) {
                try {
                    T value = future.get();
                    if (restore) throw new JqlException("Database operation interrupted");
                    return value;
                } catch (InterruptedException e) {
                    restore = true;
                    interrupted.set(true);
                    Thread thread = worker.get();
                    if (thread != null) {
                        thread.interrupt();
                        java.sql.Statement statement = statements.get(thread);
                        if (statement != null) {
                            try { statement.cancel(); } catch (java.sql.SQLException ignored) { /* Best effort; cleanup still waits for worker. */ }
                        }
                    }
                } catch (ExecutionException e) {
                    return rethrow(e.getCause());
                }
            }
        } finally {
            if (restore) Thread.currentThread().interrupt();
        }
    }
    private <T> T scoped(Callable<T> task) {
        boolean acquired = false;
        try {
            permits.acquire();
            acquired = true;
            if (closed.get()) throw new IllegalStateException("Jql is closed");
            inScope.set(true);
            return invoke(task);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new JqlException("Interrupted waiting for database capacity", e);
        } finally {
            statements.remove(Thread.currentThread());
            inScope.remove();
            if (acquired) permits.release();
        }
    }
    private static <T> T invoke(Callable<T> task) {
        try { return task.call(); }
        catch (RuntimeException | Error e) { throw e; }
        catch (Exception e) { throw new JqlException("Database scope failed", e); }
    }
    private static <T> T rethrow(Throwable cause) {
        if (cause instanceof RuntimeException e) throw e;
        if (cause instanceof Error e) throw e;
        throw new JqlException("Database scope failed", cause);
    }
    /** Starts a managed resource-owning producer for a lazy result stream. */
    public <T> Future<T> submit(Callable<T> task, java.util.function.Consumer<Thread> onStart) {
        if (closed.get()) throw new IllegalStateException("Jql is closed");
        return executor.submit(() -> {
            onStart.accept(Thread.currentThread());
            return scoped(task);
        });
    }
    /** Best-effort cancellation; callers must still await worker cleanup. */
    public void cancel(Thread thread) {
        if (thread == null) return;
        thread.interrupt();
        java.sql.Statement statement = statements.get(thread);
        if (statement != null) {
            try { statement.cancel(); } catch (java.sql.SQLException ignored) { /* The driver may not support cancellation. */ }
        }
    }
    /** Rejects resource shutdown from a callback before acquiring lifecycle locks. */
    public void checkCloseAllowed() {
        if (inScope.get()) throw new IllegalStateException("Cannot close Jql from an active database scope");
    }
    /** Registers the active statement for best-effort cancellation from an interrupted caller. */
    public void track(java.sql.Statement statement) throws java.sql.SQLException {
        if (Thread.currentThread().isInterrupted()) throw new java.sql.SQLException("Operation interrupted before statement execution");
        statements.put(Thread.currentThread(), statement);
    }
    /** Rejects new work and waits for submitted workers; never call from a database callback. */
    @Override public void close() {
        checkCloseAllowed();
        if (closed.compareAndSet(false, true)) {
            executor.close();
            permits.acquireUninterruptibly(config.maxConcurrency());
            permits.release(config.maxConcurrency());
        }
    }
}
