package io.github.lemadane.jql;

import io.github.lemadane.jql.dialect.SqlDialect;
import io.github.lemadane.jql.exception.*;
import io.github.lemadane.jql.mapping.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;
import java.nio.file.Path;
import java.math.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class JqlIntegrationTest {
    @TempDir Path directory;
    Jql db;
    record User(long id, String firstName, String email, boolean active, int age) {}
    record CreateUser(String firstName, String email, boolean active, int age) {}
    public static class UserPojo {
        public long id;
        private String firstName;
        public String email;
        public boolean active;
        public int age;
        public UserPojo() {}
    }
    @BeforeEach void setup() {
        db = Jql.connect("jdbc:sqlite:" + directory.resolve("test.db"));
        db.schema().createTable("users", table -> {
            table.id();
            table.string("first_name", 100).notNull();
            table.string("email").unique();
            table.bool("active").defaultValue(true);
            table.integer("age").defaultValue(18);
        });
    }
    @AfterEach void cleanup() { db.close(); }
    long add(String name, int age) {
        return db.table("users").insertGetId(new CreateUser(name, name + "@example.com", true, age), Long.class);
    }
    @Test void crudRecordsPojoAndCustomMapping() {
        long id = add("Lemuel", 25);
        User user = db.table("users").findOrFail(id, User.class);
        assertEquals("Lemuel", user.firstName());
        assertTrue(user.active());
        assertEquals("Lemuel", db.table("users").first(UserPojo.class).orElseThrow().firstName);
        assertEquals(List.of("Lemuel"), db.table("users").get(row -> row.getString("first_name")));
        assertEquals(1, db.table("users").where("id", id).update().set("first_name", "Lem").set("active", false).execute());
        assertFalse(db.table("users").findOrFail(id, User.class).active());
        assertEquals(1, db.table("users").where("id", id).increment("age", 2));
        assertEquals(1, db.table("users").where("id", id).decrement("age", 1));
        assertEquals(26, db.table("users").value("age", Integer.class).orElseThrow());
        assertEquals(1, db.table("users").where("id", id).delete());
        assertTrue(db.table("users").find(id).isEmpty());
        assertThrows(RecordNotFoundException.class, () -> db.table("users").firstOrFail());
    }
    @Test void conditionsAndBindingOrder() {
        add("Alice", 20); add("Bob", 30); add("Carol", 40);
        var query = db.table("users").where("active", true)
                .where(group -> group.where("first_name", "Alice").orWhere("age", ">=", 40));
        assertEquals(List.of(true, "Alice", 40), query.bindings());
        assertEquals(2, query.get().size());
        assertEquals(1, db.table("users").whereBetween("age", 25, 35).count());
        assertEquals(2, db.table("users").whereNotBetween("age", 25, 35).count());
        assertEquals(1, db.table("users").whereIn("age", List.of(20)).count());
        assertEquals(0, db.table("users").whereIn("id", List.of()).count());
        assertEquals(3, db.table("users").whereNotIn("id", List.of()).count());
        assertEquals(1, db.table("users").whereLike("first_name", "A%").count());
        assertEquals(2, db.table("users").whereNotLike("first_name", "A%").count());
        assertEquals(1, db.table("users").whereRaw("LOWER(first_name) = LOWER(?)", "ALICE").count());
        assertEquals(3, db.table("users").whereNotNull("email").count());
        assertEquals(0, db.table("users").whereNull("email").count());
        assertEquals(1, db.table("users").where("age", 20).orWhere("age", 30).where("first_name", "Bob").count());
    }
    @Test void querySnapshotsDoNotLeak() throws Exception {
        add("Alice", 20); add("Bob", 30);
        var base = db.table("users").where("active", true);
        var one = base.where("age", 20);
        var two = base.where("age", 30);
        assertEquals(List.of(true), base.bindings());
        assertEquals(1, one.count()); assertEquals(1, two.count()); assertEquals(2, base.count());
        base.first(); base.count(); base.paginate(1, 1);
        assertEquals(List.of(true), base.bindings());
        assertFalse(base.toSql().contains("LIMIT"));
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var futures = new ArrayList<Future<Long>>();
            for (int i = 0; i < 30; i++) futures.add(executor.submit(() -> base.where("age", 20).count()));
            for (var future : futures) assertEquals(1L, future.get());
        }
    }
    @Test void unsafeWritesAreRejectedIncludingTautologies() {
        add("A", 20);
        assertThrows(IllegalStateException.class, () -> db.table("users").delete());
        assertThrows(IllegalStateException.class, () -> db.table("users").update(Map.of("age", 1)));
        assertThrows(IllegalStateException.class, () -> db.table("users").where(g -> g).delete());
        assertThrows(IllegalStateException.class, () -> db.table("users").whereNotIn("id", List.of()).delete());
        assertThrows(IllegalStateException.class, () -> db.table("users").where("id", 1).orWhereNotIn("id", List.of()).delete());
        assertThrows(IllegalStateException.class, () -> db.table("users").whereRaw("1=1").delete());
        assertThrows(IllegalStateException.class, () -> db.table("users").whereColumn("id", "id").delete());
        assertEquals(0, db.table("users").whereIn("id", List.of()).delete());
        assertEquals(1, db.table("users").allowAll().delete());
    }
    @Test void sqlInjectionAndIdentifierValidation() {
        String attack = "'; DROP TABLE users; --";
        db.table("users").insert(Map.of("first_name", attack));
        assertEquals(1, db.table("users").where("first_name", attack).count());
        assertFalse(db.table("users").where("first_name", attack).toSql().contains(attack));
        assertTrue(db.schema().hasTable("users"));
        assertThrows(IllegalArgumentException.class, () -> db.table("users; DROP TABLE users"));
        assertThrows(IllegalArgumentException.class, () -> db.table("*"));
        assertThrows(IllegalArgumentException.class, () -> db.table("users").select("id as a.b"));
        assertThrows(IllegalArgumentException.class, () -> db.table("users").select("id);--"));
        assertThrows(IllegalArgumentException.class, () -> db.table("users").where("id", "= 1 OR", 1));
        assertThrows(IllegalArgumentException.class, () -> db.table("users").orderBy("id", "asc;--"));
    }
    @Test void aggregatesPaginationChunkAndDistinct() {
        add("Alice", 20); add("Bob", 30); add("Carol", 40);
        assertEquals(new BigDecimal("90"), db.table("users").sum("age").orElseThrow());
        assertEquals(30, db.table("users").avg("age", Integer.class).orElseThrow());
        assertEquals(20, db.table("users").min("age", Integer.class).orElseThrow());
        assertEquals(40, db.table("users").max("age", Integer.class).orElseThrow());
        assertTrue(db.table("users").where("age", 0).sum("age").isEmpty());
        assertTrue(db.table("users").exists());
        assertTrue(db.table("users").where("age", 0).doesntExist());
        assertEquals(List.of("Alice", "Bob", "Carol"), db.table("users").orderBy("id").pluck("first_name", String.class));
        var page = db.table("users").orderBy("id").paginate(2, 2, User.class);
        assertEquals(3, page.total()); assertEquals(2, page.lastPage());
        assertTrue(page.hasPrevious()); assertFalse(page.hasNext()); assertEquals("Carol", page.items().getFirst().firstName());
        var chunks = new ArrayList<User>();
        db.table("users").orderBy("id").chunk(2, User.class, chunks::addAll);
        assertEquals(3, chunks.size());
        assertEquals(1, db.table("users").select("active").distinct().count());
        assertEquals(3, db.table("users").select("age").groupBy("age").having("age", ">", 10).count());
    }
    @Test void batchesDefaultsNullAndFieldSelection() {
        assertEquals(2, db.table("users").insertBatch(List.of(new CreateUser("A", "a@x", true, 20), new CreateUser("B", "b@x", false, 30))).length);
        db.table("users").insert().set("first_name", "C").set("email", null).execute();
        assertEquals(18, db.table("users").where("first_name", "C").value("age", Integer.class).orElseThrow());
        assertTrue(db.table("users").where("first_name", "C").value("email").isEmpty());
        assertEquals(3, db.table("users").pluck("email").size());
        db.table("users").insert(new CreateUser("D", "d@x", false, 100), "first_name");
        assertTrue(db.table("users").where("first_name", "D").value("active", Boolean.class).orElseThrow());
        assertThrows(QueryException.class, () -> db.table("users").insertBatch(List.of(
                new CreateUser("E", "unique@x", true, 1), new CreateUser("F", "unique@x", true, 2))));
        assertEquals(4, db.table("users").count());
    }
    @Test void joinsAliasesExistsAndUnions() {
        long id = add("Alice", 20);
        db.schema().createTable("orders", t -> { t.id(); t.bigInteger("user_id").references("id", "users"); t.integer("total"); });
        db.table("orders").insert(Map.of("user_id", id, "total", 1200));
        assertEquals("Alice", db.table("orders as o").join("users as u", "o.user_id", "u.id")
                .select("o.id as order_id", "u.first_name as customer").get().getFirst().get("customer"));
        var sub = db.table("orders").whereColumn("orders.user_id", "users.id").where("total", ">", 1000);
        assertEquals(1, db.table("users").whereExists(sub).count());
        assertEquals(0, db.table("users").whereNotExists(sub).count());
        assertEquals(1, db.table("users").select("id").union(db.table("users").select("id")).count());
        assertEquals(2, db.table("users").select("id").unionAll(db.table("users").select("id")).count());
        assertThrows(MappingException.class, () -> db.table("orders").join("users", "orders.user_id", "users.id").get());
    }
    @Test void transactionsRollbackSavepointsAndThreadConfinement() {
        AtomicReference<Jql> escaped = new AtomicReference<>();
        AtomicReference<io.github.lemadane.jql.query.QueryBuilder> escapedQuery = new AtomicReference<>();
        long id = db.transactionResult(tx -> {
            escaped.set(tx);
            escapedQuery.set(tx.table("users"));
            Thread thread = Thread.currentThread();
            assertTrue(thread.isVirtual());
            var connection = tx.withConnection(c -> c);
            long created = tx.table("users").insertGetId(new CreateUser("A", "a@x", true, 20), Long.class);
            assertThrows(IllegalArgumentException.class, () -> tx.transaction(inner -> {
                assertSame(thread, Thread.currentThread()); assertSame(connection, inner.withConnection(c -> c));
                inner.table("users").insert(Map.of("first_name", "rollback"));
                throw new IllegalArgumentException("rollback nested");
            }));
            assertEquals(1, tx.table("users").count());
            tx.transaction(inner -> inner.table("users").where("id", created).increment("age", 1));
            return created;
        });
        assertEquals(21, db.table("users").findOrFail(id, User.class).age());
        assertThrows(IllegalStateException.class, () -> escaped.get().table("users"));
        assertThrows(IllegalStateException.class, () -> escapedQuery.get().insertBatch(List.of()));
        var original = new IllegalArgumentException("original");
        assertSame(original, assertThrows(IllegalArgumentException.class, () -> db.transaction(tx -> {
            tx.table("users").allowAll().delete(); throw original;
        })));
        assertEquals(1, db.table("users").count());
        db.transaction(tx -> {
            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                var future = executor.submit(() -> tx.table("users").count());
                assertInstanceOf(IllegalStateException.class, assertThrows(ExecutionException.class, future::get).getCause());
            }
        });
    }
    @Test void virtualThreadsAcrossPolicies() throws Exception {
        assertFalse(Thread.currentThread().isVirtual());
        assertTrue(db.<Boolean>withConnection(c -> Thread.currentThread().isVirtual()));
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            assertTrue(executor.submit(() -> {
                Thread current = Thread.currentThread();
                return db.withConnection(c -> Thread.currentThread() == current);
            }).get());
        }
        var source = new SQLiteDataSource(); source.setUrl("jdbc:sqlite:" + directory.resolve("caller.db"));
        try (var caller = Jql.connect(source, new JqlConfig(JqlConfig.ExecutionPolicy.VIRTUAL_THREAD_BOUND, 2, 1, null))) {
            assertTrue(caller.<Boolean>withConnection(c -> Thread.currentThread().isVirtual()));
        }
    }
    @Test void mappingRejectsMissingNullAndOverflow() {
        record Needs(long id, String missing) {}
        add("A", 20);
        assertThrows(MappingException.class, () -> db.table("users").get(Needs.class));
        assertThrows(MappingException.class, () -> db.query("SELECT NULL AS id, 'A' AS first_name, 'x' AS email, 1 AS active, 1 AS age").get(User.class));
        assertThrows(MappingException.class, () -> TypeConverter.convert(Long.MAX_VALUE, Integer.class));
        assertThrows(MappingException.class, () -> TypeConverter.convert("1.5", Integer.class));
        assertThrows(MappingException.class, () -> TypeConverter.convert("maybe", Boolean.class));
        assertThrows(MappingException.class, () -> db.query("SELECT 1 AS first_name, 2 AS firstName").get(UserPojo.class));
        UUID uuid = UUID.randomUUID();
        assertEquals(uuid, db.query("SELECT ? AS id", uuid).get(UUID.class).getFirst());
        assertEquals(new BigInteger("123"), TypeConverter.convert("123", BigInteger.class));
    }
    @Test void schemaMetadataAndEscapedDefaults() {
        db.schema().createTableIfNotExists("users", t -> t.id());
        assertTrue(db.schema().hasColumn("users", "first_name"));
        assertFalse(db.schema().hasColumn("users", "missing"));
        assertFalse(db.schema().hasTable("user_"));
        db.schema().createTable("defaults", t -> { t.id(); t.string("name").defaultValue("O'Brien"); });
        db.table("defaults").insert(Map.of());
        assertEquals("O'Brien", db.table("defaults").value("name").orElseThrow());
        db.schema().index("defaults", "defaults_name", true, "name");
        db.schema().renameTable("defaults", "renamed");
        assertTrue(db.schema().hasTable("renamed"));
        db.schema().dropTable("renamed"); db.schema().dropTableIfExists("renamed");
        assertFalse(db.schema().hasTable("renamed"));
    }
}
