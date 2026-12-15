package io.github.lemadane.jql;

import io.github.lemadane.jql.dialect.SqlDialect;
import io.github.lemadane.jql.exception.JqlException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;
import javax.sql.DataSource;
import java.io.PrintWriter;
import java.lang.reflect.*;
import java.nio.file.Path;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.logging.Logger;
import static org.junit.jupiter.api.Assertions.*;

class LifecycleTest {
    @TempDir Path directory;
    static final class TrackedSource implements DataSource, AutoCloseable {
        final SQLiteDataSource delegate = new SQLiteDataSource();
        final AtomicInteger opened = new AtomicInteger(), closed = new AtomicInteger();
        final AtomicInteger statements = new AtomicInteger(), statementsClosed = new AtomicInteger();
        final AtomicInteger active = new AtomicInteger(), peak = new AtomicInteger();
        boolean sourceClosed;
        final AtomicInteger cancellations = new AtomicInteger(), timeout = new AtomicInteger();
        java.util.function.Consumer<Connection> configure = c -> {};
        TrackedSource(Path path) { delegate.setUrl("jdbc:sqlite:" + path); }
        public Connection getConnection() throws SQLException {
            assertTrue(Thread.currentThread().isVirtual(), "JDBC acquisition must use a virtual thread");
            Connection connection = delegate.getConnection(); configure.accept(connection); opened.incrementAndGet();
            peak.accumulateAndGet(active.incrementAndGet(), Math::max);
            return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                try {
                    if (method.getName().equals("close")) { closed.incrementAndGet(); active.decrementAndGet(); }
                    Object result = method.invoke(connection, args);
                    if (result instanceof PreparedStatement statement) {
                        statements.incrementAndGet();
                        return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{PreparedStatement.class}, (p, m, a) -> {
                            if (m.getName().startsWith("execute")) assertTrue(Thread.currentThread().isVirtual(), "SQL must execute on a virtual thread");
                            if (m.getName().equals("close")) statementsClosed.incrementAndGet();
                            if (m.getName().equals("cancel")) cancellations.incrementAndGet();
                            if (m.getName().equals("setQueryTimeout")) timeout.set((Integer) a[0]);
                            try { return m.invoke(statement, a); } catch (InvocationTargetException e) { throw e.getCause(); }
                        });
                    }
                    return result;
                } catch (InvocationTargetException e) { throw e.getCause(); }
            });
        }
        public Connection getConnection(String u, String p) throws SQLException { return getConnection(); }
        public void close() { sourceClosed = true; }
        public PrintWriter getLogWriter() { return null; }
        public void setLogWriter(PrintWriter writer) {}
        public void setLoginTimeout(int seconds) {}
        public int getLoginTimeout() { return 0; }
        public Logger getParentLogger() { return Logger.getGlobal(); }
        public <T> T unwrap(Class<T> type) throws SQLException { throw new SQLException("Not a wrapper"); }
        public boolean isWrapperFor(Class<?> type) { return false; }
    }
    @Test void allSqlFamiliesExecuteOnVirtualThreads() {
        for (var policy : JqlConfig.ExecutionPolicy.values()) {
            var source = new TrackedSource(directory.resolve(policy.name() + ".db"));
            try (var db = Jql.connect(source, new JqlConfig(policy, 2, 5, null))) {
                db.schema().createTable("items", table -> { table.id(); table.string("name"); });
                long id = db.table("items").insertGetId(Map.of("name", "first"), Long.class);
                db.table("items").where("id", id).update(Map.of("name", "updated"));
                db.table("items").insertBatch(List.of(Map.of("name", "second"), Map.of("name", "third")));
                assertEquals(3, db.table("items").count());
                db.transaction(tx -> {
                    assertTrue(Thread.currentThread().isVirtual());
                    tx.transaction(nested -> nested.table("items").where("id", id).delete());
                });
                if (policy == JqlConfig.ExecutionPolicy.VIRTUAL) {
                    try (var rows = db.table("items").stream()) { assertEquals(2, rows.count()); }
                }
                db.migrations().migrate();
                assertTrue(source.statements.get() > 0);
            }
        }
    }
    @Test void scopesCloseOnSuccessSqlFailureAndMappingFailure() {
        var source = new TrackedSource(directory.resolve("tracked.db"));
        try (var db = Jql.connect(source)) {
            db.execute("CREATE TABLE users (id INTEGER)");
            db.execute("INSERT INTO users VALUES (?)", 1);
            assertEquals(1, db.table("users").count());
            assertThrows(JqlException.class, () -> db.execute("INVALID SQL"));
            assertThrows(IllegalArgumentException.class, () -> db.table("users").get(row -> { throw new IllegalArgumentException(); }));
            assertEquals(source.opened.get(), source.closed.get());
            assertEquals(source.statements.get(), source.statementsClosed.get());
        }
        assertFalse(source.sourceClosed);
        try (var db = Jql.connectOwned(source, JqlConfig.defaults())) { db.query("SELECT 1").get(); }
        assertTrue(source.sourceClosed);
    }
    @Test void concurrencyIsBoundedAndShutdownRejectsWork() throws Exception {
        var source = new TrackedSource(directory.resolve("bounded.db"));
        var config = new JqlConfig(JqlConfig.ExecutionPolicy.VIRTUAL, 2, 1, SqlDialect.SQLITE);
        var db = Jql.connect(source, config);
        var entered = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(8)) {
            var futures = new ArrayList<Future<Integer>>();
            for (int i = 0; i < 8; i++) futures.add(executor.submit(() -> db.withConnection(c -> {
                entered.countDown();
                try { if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("timeout"); }
                catch (InterruptedException e) { throw new AssertionError(e); }
                return 1;
            })));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertEquals(2, source.peak.get());
            release.countDown();
            for (var future : futures) assertEquals(1, future.get(5, TimeUnit.SECONDS));
        } finally { release.countDown(); db.close(); }
        assertEquals(source.opened.get(), source.closed.get());
        assertThrows(IllegalStateException.class, () -> db.query("SELECT 1").get());
        db.close();
    }
    @Test void interruptionWaitsForConnectionCleanupAndRestoresStatus() throws Exception {
        var source = new TrackedSource(directory.resolve("interrupt.db"));
        try (var db = Jql.connect(source)) {
            var started = new CountDownLatch(1);
            var cleanupAllowed = new CountDownLatch(1);
            var interruptedWorker = new CountDownLatch(1);
            var status = new AtomicBoolean();
            var failure = new AtomicReference<Throwable>();
            Thread caller = Thread.ofPlatform().start(() -> {
                try {
                    db.withConnection(c -> {
                        started.countDown();
                        try { Thread.sleep(30_000); }
                        catch (InterruptedException e) { interruptedWorker.countDown(); }
                        try { cleanupAllowed.await(); } catch (InterruptedException e) { throw new AssertionError(e); }
                        return null;
                    });
                } catch (Throwable e) { failure.set(e); status.set(Thread.currentThread().isInterrupted()); }
            });
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS));
                caller.interrupt();
                assertTrue(interruptedWorker.await(5, TimeUnit.SECONDS));
                assertTrue(caller.isAlive());
                assertEquals(1, source.active.get());
            } finally { cleanupAllowed.countDown(); caller.join(5000); }
            assertFalse(caller.isAlive()); assertTrue(status.get()); assertInstanceOf(JqlException.class, failure.get());
            assertEquals(0, source.active.get());
        }
    }
    @Test void closingFromCallbackFailsWithoutDeadlock() {
        var source = new TrackedSource(directory.resolve("close.db"));
        try (var db = Jql.connect(source)) {
            assertThrows(IllegalStateException.class, () -> db.withConnection(c -> { db.close(); return null; }));
            assertEquals(1, db.query("SELECT 1 AS value").get(Integer.class).getFirst());
        }
    }
    @Test void cancellationReachesActiveStatementAndTimeoutIsConfigured() throws Exception {
        var source = new TrackedSource(directory.resolve("cancel.db"));
        var executing = new CountDownLatch(1);
        source.configure = connection -> {
            try {
                org.sqlite.ProgressHandler.setHandler(connection, 1000, new org.sqlite.ProgressHandler() {
                    @Override protected int progress() { executing.countDown(); return 0; }
                });
            } catch (SQLException e) { throw new AssertionError(e); }
        };
        var config = new JqlConfig(JqlConfig.ExecutionPolicy.VIRTUAL, 2, 7, SqlDialect.SQLITE);
        try (var db = Jql.connect(source, config)) {
            var failure = new AtomicReference<Throwable>();
            var interrupted = new AtomicBoolean();
            Thread caller = Thread.ofPlatform().start(() -> {
                try {
                    db.query("WITH RECURSIVE numbers(n) AS (VALUES(1) UNION ALL SELECT n+1 FROM numbers WHERE n<1000000000) SELECT SUM(n) FROM numbers").get();
                } catch (Throwable e) { failure.set(e); interrupted.set(Thread.currentThread().isInterrupted()); }
            });
            assertTrue(executing.await(5, TimeUnit.SECONDS));
            caller.interrupt();
            caller.join(10_000);
            assertFalse(caller.isAlive(), "JDBC cancellation must complete before the deadline");
            assertInstanceOf(JqlException.class, failure.get());
            assertTrue(interrupted.get()); assertTrue(source.cancellations.get() >= 1);
            assertEquals(7, source.timeout.get()); assertEquals(0, source.active.get());
            assertEquals(source.statements.get(), source.statementsClosed.get());
        }
    }

}
