package io.github.lemadane.jql.execution;

import io.github.lemadane.jql.Jql;
import io.github.lemadane.jql.compiler.CompiledQuery;
import io.github.lemadane.jql.exception.JqlException;
import io.github.lemadane.jql.mapping.RowMapper;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;
import java.util.stream.*;

/** Bounded producer stream: one worker owns all JDBC resources until completion or close. */
public final class JdbcStream<T> implements AutoCloseable {
    private record Item<T>(T value, Throwable failure, boolean done) {}
    private final BlockingQueue<Item<T>> queue = new ArrayBlockingQueue<>(32);
    private final ExecutionEngine engine;
    private final Jql db;
    private final CompiledQuery query;
    private final RowMapper<T> mapper;
    private final Runnable onClose;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicReference<Thread> worker = new AtomicReference<>();
    private Future<?> future;
    /** Creates JdbcStream with the supplied configuration or immutable values. */
    public JdbcStream(ExecutionEngine engine, Jql db, CompiledQuery query, RowMapper<T> mapper, Runnable onClose) {
        this.engine = engine; this.db = db; this.query = query; this.mapper = mapper; this.onClose = onClose;
    }
    private synchronized void start() {
        if (closed.get()) return;
        if (future != null) return;
        future = engine.submit(() -> {
            worker.set(Thread.currentThread());
            try {
                if (closed.get()) return null;
                db.withConnection(connection -> {
                    try (var statement = db.prepare(connection, query); var result = statement.executeQuery()) {
                        while (!closed.get() && result.next()) {
                            T row = mapper.map(Jql.readRow(result));
                            try { queue.put(new Item<>(row, null, false)); }
                            catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
                        }
                    }
                    return null;
                });
                if (!closed.get()) queue.put(new Item<>(null, null, true));
            } catch (Throwable failure) {
                if (!closed.get()) {
                    try { queue.put(new Item<>(null, failure, true)); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                }
            }
            return null;
        }, thread -> {
            worker.set(thread);
            if (closed.get()) thread.interrupt();
        });
    }
    /** Returns a sequential stream. Always use try-with-resources, especially for short-circuit operations. */
    public Stream<T> stream() {
        var spliterator = new Spliterators.AbstractSpliterator<T>(Long.MAX_VALUE, Spliterator.ORDERED) {
            /** Prevents parallel splitting of this resource-owning stream. */
            @Override public Spliterator<T> trySplit() { return null; }
            @Override public boolean tryAdvance(Consumer<? super T> action) {
                if (closed.get()) return false;
                try {
                    start();
                    Item<T> item;
                    while ((item = queue.poll(100, TimeUnit.MILLISECONDS)) == null) {
                        if (closed.get()) return false;
                        if (future.isDone()) {
                            try { future.get(); }
                            catch (ExecutionException e) { throw new JqlException("Stream producer failed", e.getCause()); }
                            return false;
                        }
                    }
                    if (item.done()) {
                        close();
                        if (item.failure() instanceof RuntimeException e) throw e;
                        if (item.failure() instanceof Error e) throw e;
                        if (item.failure() != null) throw new JqlException("Streaming query failed", item.failure());
                        return false;
                    }
                    action.accept(item.value());
                    return true;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt(); close();
                    throw new JqlException("Stream consumption interrupted", e);
                } catch (RuntimeException | Error e) { close(); throw e; }
            }
        };
        return StreamSupport.stream(spliterator, false).onClose(this::close);
    }
    /** Cancels the producer and waits until its connection is closed. */
    @Override public void close() {
        if (Thread.currentThread() == worker.get()) throw new IllegalStateException("Cannot close stream from its row mapper");
        if (!closed.compareAndSet(false, true)) return;
        Future<?> running;
        synchronized (this) { running = future; }
        engine.cancel(worker.get());
        boolean interrupted = false;
        if (running != null) {
            for (;;) {
                try { running.get(); break; }
                catch (InterruptedException e) { interrupted = true; engine.cancel(worker.get()); }
                catch (ExecutionException e) { break; }
            }
        }
        queue.clear(); queue.offer(new Item<>(null, null, true));
        onClose.run();
        if (interrupted) Thread.currentThread().interrupt();
    }
}
