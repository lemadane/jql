package io.github.lemadane.jql;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real server smoke contract. CI supplies disposable PostgreSQL and MySQL services. */
class ServerDatabaseTest {
    record User(long id, String name, boolean active) {}
    @Test @EnabledIfEnvironmentVariable(named = "JQL_POSTGRES_URL", matches = ".+")
    void postgres() { verify(System.getenv("JQL_POSTGRES_URL"), true); }
    @Test @EnabledIfEnvironmentVariable(named = "JQL_MYSQL_URL", matches = ".+")
    void mysql() { verify(System.getenv("JQL_MYSQL_URL"), false); }
    @Test @EnabledIfEnvironmentVariable(named = "JQL_ORACLE_URL", matches = ".+")
    void oracle() {
        verify(System.getenv("JQL_ORACLE_URL"), false);
        try (var db = Jql.connect(System.getenv("JQL_ORACLE_URL"), System.getenv("JQL_ORACLE_USER"), System.getenv("JQL_ORACLE_PASSWORD"))) {
            String table = "oracle_" + UUID.randomUUID().toString().replace("-", "");
            db.schema().createTableIfNotExists(table, t -> { t.id(); t.string("name").unique(); t.bool("active").defaultValue(true); });
            try {
                db.schema().createTableIfNotExists(table, t -> t.id());
                assertTrue(db.schema().hasTable(table));
                assertTrue(db.schema().hasColumn(table, "name"));
                assertEquals(1, db.table(table).insertOrIgnore(Map.of("name", "first")));
                assertEquals(0, db.table(table).insertOrIgnore(Map.of("name", "first")));
                db.table(table).upsert(Map.of("name", "new", "active", false), List.of("name"), List.of("active"));
                assertEquals(2, db.table(table).count());
                assertEquals(2, db.table(table + " as u").select("u.id as key").get().size());
                assertTrue(db.table(table).where("name", "first").exists());
                assertEquals(1, db.table(table).where("name", "first").update(Map.of("active", false)));
                assertEquals(1, db.table(table).orderBy("id").offset(1).get().size());
                assertEquals(1, db.table(table).orderBy("id").limit(1).get().size());
                db.transaction(tx -> tx.transaction(inner -> inner.table(table).insert(Map.of("name", "nested commit"))));
                assertEquals(3, db.table(table).count());
                assertThrows(io.github.lemadane.jql.exception.UnsupportedDialectException.class, () -> db.migrations().migrate());
            } finally { db.schema().dropTableIfExists(table); }
            db.schema().dropTableIfExists(table);
        }
    }
    void verify(String url, boolean postgres) {
        String table = "jql_test_" + UUID.randomUUID().toString().replace("-", "");
        try (var db = url.startsWith("jdbc:oracle:")
                ? Jql.connect(url, System.getenv("JQL_ORACLE_USER"), System.getenv("JQL_ORACLE_PASSWORD"))
                : Jql.connect(url)) {
            assertTrue(db.<Boolean>withConnection(c -> Thread.currentThread().isVirtual()));
            db.schema().createTable(table, t -> { t.id(); t.string("name").unique().notNull(); t.bool("active").defaultValue(true); });
            try {
                long id = db.table(table).insertGetId(Map.of("name", "first"), Long.class);
                assertTrue(db.table(table).findOrFail(id, User.class).active());
                db.table(table).upsert(Map.of("name", "first", "active", false), List.of("name"), List.of("active"));
                assertFalse(db.table(table).findOrFail(id, User.class).active());
                assertEquals(0, db.table(table).insertOrIgnore(Map.of("name", "first")));
                assertThrows(IllegalStateException.class, () -> db.transaction(tx -> {
                    tx.table(table).insert(Map.of("name", "rollback")); throw new IllegalStateException("rollback");
                }));
                db.transaction(tx -> {
                    assertThrows(IllegalStateException.class, () -> tx.transaction(inner -> {
                        inner.table(table).insert(Map.of("name", "nested")); throw new IllegalStateException("nested");
                    }));
                });
                assertEquals(1, db.table(table).count());
                assertEquals(2, db.table(table).insertBatch(List.of(Map.of("name", "second"), Map.of("name", "third"))).length);
                assertEquals(3, db.table(table).orderBy("id").paginate(1, 2, User.class).total());
                try (var stream = db.table(table).stream(User.class)) { assertEquals(3, stream.count()); }
                assertEquals(1, db.table(table).where("id", id).delete());
            } finally { db.schema().dropTable(table); }
            if (postgres) verifyUuid(db, table);
        }
    }
    void verifyUuid(Jql db, String table) {
        db.schema().createTable(table, t -> t.uuid("id").primary());
        try {
            UUID id = UUID.randomUUID();
            assertEquals(id, db.table(table).insertGetId(Map.of("id", id), UUID.class));
            assertEquals(id, db.table(table).value("id", UUID.class).orElseThrow());
        } finally { db.schema().dropTable(table); }
    }
}
