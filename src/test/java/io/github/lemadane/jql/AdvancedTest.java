package io.github.lemadane.jql;

import io.github.lemadane.jql.dialect.SqlDialect;
import io.github.lemadane.jql.exception.*;
import io.github.lemadane.jql.migration.*;
import io.github.lemadane.jql.schema.Schema;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class AdvancedTest {
    @TempDir Path directory;
    Jql db;
    LifecycleTest.TrackedSource source;
    record User(long id, String name) {}
    @BeforeEach void setup() {
        source = new LifecycleTest.TrackedSource(directory.resolve("advanced.db"));
        db = Jql.connect(source);
        db.schema().createTable("users", t -> { t.id(); t.string("name").unique(); });
    }
    @AfterEach void close() { db.close(); }
    @Test void upsertIgnoreGeneratedUuidAndCteBindings() {
        db.table("users").insert(Map.of("name", "A"));
        assertEquals(0, db.table("users").insertOrIgnore(Map.of("name", "A")));
        db.table("users").upsert(Map.of("id", 1, "name", "B"), List.of("id"), List.of("name"));
        assertEquals("B", db.table("users").value("name").orElseThrow());
        var cte = db.table("users").where("name", "B");
        var query = db.table("active_users").with("active_users", cte).where("id", 1);
        assertEquals(List.of("B", 1), query.bindings()); assertEquals(1, query.count());
        db.schema().createTable("uuid_users", t -> { t.uuid("key").primary(); t.string("name"); });
        UUID id = UUID.randomUUID();
        assertEquals(id, db.table("uuid_users").primaryKey("key").insertGetId(Map.of("key", id, "name", "A"), UUID.class));
        var joined = db.table("users as a").join("users as b", on -> on.whereColumn("a.id", "b.id").where("b.name", "B"))
                .where("a.id", 1).select("a.id");
        assertEquals(List.of("B", 1), joined.bindings()); assertEquals(1, joined.count());
        assertEquals(1L, joined.sum("a.id", Long.class).orElseThrow());
    }
    void seed(int count) {
        var rows = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < count; i++) rows.add(Map.of("name", "User" + i));
        db.table("users").insertBatch(rows);
    }
    @Test void streamsCloseOnCompletionEarlyExitAndConsumerFailure() {
        seed(100);
        try (var rows = db.table("users").orderBy("id").stream(User.class)) { assertEquals(100, rows.count()); }
        assertEquals(0, source.active.get());
        try (var rows = db.table("users").stream(User.class)) { assertTrue(rows.findFirst().isPresent()); }
        assertEquals(0, source.active.get());
        try (var rows = db.table("users").stream(User.class)) {
            assertThrows(IllegalArgumentException.class, () -> rows.forEach(row -> { throw new IllegalArgumentException("consumer failed"); }));
            assertEquals(0, source.active.get());
        }
        try (var rows = db.table("users").stream(row -> { throw new MappingException("mapper failed"); })) {
            assertThrows(MappingException.class, rows::toList);
        }
        assertEquals(source.opened.get(), source.closed.get());
        assertEquals(source.statements.get(), source.statementsClosed.get());
    }
    @Test void databaseCloseClosesAbandonedStreams() {
        seed(100);
        var stream = db.table("users").stream();
        assertTrue(stream.findFirst().isPresent());
        db.close();
        assertEquals(0, source.active.get());
        stream.close();
    }
    static Migration create(String name) {
        return new Migration() {
            public void up(Schema schema) { schema.createTable(name, t -> t.id()); }
            public void down(Schema schema) { schema.dropTable(name); }
        };
    }
    @Test void migrationsTrackChecksumsOrderBatchesAndRollback() {
        var manager = db.migrations().register("002", "b".repeat(64), create("second"))
                .register("001", "a".repeat(64), create("first"));
        assertFalse(manager.status().getFirst().applied());
        manager.migrate(); manager.migrate();
        assertTrue(db.schema().hasTable("first")); assertTrue(db.schema().hasTable("second"));
        assertEquals(List.of("001", "002"), manager.status().stream().map(MigrationManager.Status::version).toList());
        assertTrue(manager.status().stream().allMatch(MigrationManager.Status::applied));
        var tampered = db.migrations().register("001", "c".repeat(64), create("first")).register("002", "b".repeat(64), create("second"));
        assertThrows(JqlException.class, tampered::migrate);
        manager.rollback();
        assertFalse(db.schema().hasTable("first")); assertFalse(db.schema().hasTable("second"));
        assertTrue(manager.status().stream().noneMatch(MigrationManager.Status::applied));
    }
    @Test void failedMigrationRollsBackDdlAndHistory() {
        var manager = db.migrations().register("001", "a".repeat(64), create("first"))
                .register("002", "b".repeat(64), new Migration() {
                    public void up(Schema schema) { schema.createTable("second", t -> t.id()); throw new IllegalStateException("failure"); }
                    public void down(Schema schema) { schema.dropTable("second"); }
                });
        assertThrows(JqlException.class, manager::migrate);
        assertFalse(db.schema().hasTable("first")); assertFalse(db.schema().hasTable("second"));
        assertEquals(0, db.table("jql_migrations").count());
    }
    @Test void concurrentMigratorsApplyOnlyOnce() throws Exception {
        var first = db.migrations().register("001", "a".repeat(64), create("once"));
        var second = db.migrations().register("001", "a".repeat(64), create("once"));
        first.status();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(first::migrate); var b = executor.submit(second::migrate);
            a.get(10, TimeUnit.SECONDS); b.get(10, TimeUnit.SECONDS);
        }
        assertEquals(1, db.table("jql_migrations").count());
    }
    @Test void dialectCompilersValidateCapabilitiesAndQuoting() {
        assertEquals("`users`.`id`", SqlDialect.MYSQL.name("users.id"));
        assertEquals("\"users\".\"name\" AS \"customer\"", SqlDialect.POSTGRESQL.identifier("users.name as customer"));
        assertEquals(" LIMIT -1 OFFSET 2", SqlDialect.SQLITE.pagination(null, 2));
        assertEquals(" OFFSET 2", SqlDialect.POSTGRESQL.pagination(null, 2));
        assertTrue(SqlDialect.MYSQL.pagination(null, 2).contains("18446744073709551615"));
        assertThrows(UnsupportedDialectException.class, () -> SqlDialect.MYSQL.requireJoin("FULL"));
        assertSame(SqlDialect.ORACLE, SqlDialect.detect("Oracle"));
        assertEquals(" OFFSET 2 ROWS FETCH NEXT 3 ROWS ONLY", SqlDialect.ORACLE.pagination(3, 2));
        assertEquals("", SqlDialect.ORACLE.pagination(null, null));
        assertEquals("\"users\" \"u\"", SqlDialect.ORACLE.tableIdentifier("users as u"));
        assertThrows(UnsupportedDialectException.class, () -> SqlDialect.ORACLE.defaultInsert("users"));
        assertThrows(IllegalArgumentException.class, () -> SqlDialect.ORACLE.upsert(
                "INSERT INTO \"users\" (\"id\") VALUES (?)", List.of("id"), List.of("id")));
        assertThrows(IllegalArgumentException.class, () -> SqlDialect.ORACLE.upsert(
                "INSERT INTO \"users\" (\"id\") VALUES (?)", List.of("absent"), List.of("id")));
        assertThrows(UnsupportedDialectException.class, () -> SqlDialect.detect("Unknown"));
        assertSame(SqlDialect.POSTGRESQL, SqlDialect.detect("PostgreSQL"));
        assertSame(SqlDialect.MYSQL, SqlDialect.detect("MySQL"));
        assertTrue(SqlDialect.MYSQL.upsert("INSERT INTO x VALUES (?)", List.of("id"), List.of("name")).contains("ON DUPLICATE KEY UPDATE"));
    }
    @Test void closingQueuedStreamDoesNotWaitForAnotherStreamToReleaseCapacity() throws Exception {
        seed(100);
        var config = new JqlConfig(JqlConfig.ExecutionPolicy.VIRTUAL, 1, 10, SqlDialect.SQLITE);
        try (var limited = Jql.connect(source, config);
                var active = limited.table("users").stream();
                var queued = limited.table("users").stream()) {
            assertTrue(active.findFirst().isPresent());
            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                var cursor = queued.spliterator();
                var traversing = executor.submit(() -> cursor.tryAdvance(row -> {}));
                var closing = executor.submit(queued::close);
                closing.get(5, TimeUnit.SECONDS);
                assertFalse(traversing.get(5, TimeUnit.SECONDS));
            }
        }
        assertEquals(0, source.active.get());
    }

}
