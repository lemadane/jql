package io.github.lemadane.jql;

import io.github.lemadane.jql.dialect.SqlDialect;
import io.github.lemadane.jql.exception.*;
import io.github.lemadane.jql.listener.QueryListener;
import io.github.lemadane.jql.mapping.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;
import java.nio.file.Path;
import java.math.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class EdgeCasesTest {
    @TempDir Path directory;
    Jql db;
    record User(long id, String name) {}
    @BeforeEach void open() {
        db = Jql.connect("jdbc:sqlite:" + directory.resolve("edges.db"));
        db.execute("CREATE TABLE users (id INTEGER PRIMARY KEY, name TEXT, created_at TEXT)");
        db.table("users").insertBatch(List.of(Map.of("id", 1, "name", "A"), Map.of("id", 2, "name", "B"), Map.of("id", 3, "name", "C")));
    }
    @AfterEach void close() { db.close(); }
    @Test void keysetAndSimplePaginationRemainStableAfterDeletes() {
        var query = db.table("users");
        var page = query.cursorPaginate(2, null, User.class);
        assertEquals(2, page.items().size()); assertTrue(page.hasNext());
        db.table("users").where("id", 1).delete();
        var next = query.cursorPaginate(2, page.nextCursor().orElseThrow(), User.class);
        assertEquals(3, next.items().getFirst().id()); assertFalse(next.hasNext());
        var ids = new ArrayList<Long>();
        query.chunkById(1, User.class, rows -> { ids.add(rows.getFirst().id()); db.table("users").where("id", rows.getFirst().id()).delete(); });
        assertEquals(List.of(2L, 3L), ids);
        assertTrue(query.cursorPaginate(1, null, User.class).items().isEmpty());
        assertThrows(IllegalStateException.class, () -> query.orderByDesc("id").cursorPaginate(2, null, User.class));
        assertThrows(IllegalStateException.class, () -> query.limit(1).cursorPaginate(2, null, User.class));
        assertThrows(IllegalArgumentException.class, () -> query.cursorPaginate(0, null, User.class));
        var simple = query.simplePaginate(2, 2, User.class);
        assertFalse(simple.hasNext()); assertTrue(simple.hasPrevious());
    }
    @Test void predicateVariantsAndNullComparisons() {
        assertEquals(2, db.table("users").whereNot("id", 1).count());
        assertEquals(3, db.table("users").where("id", 1).orWhereNot("id", 1).count());
        assertEquals(3, db.table("users").where("id", 0).orWhereNull("created_at").count());
        assertEquals(3, db.table("users").where("id", 0).orWhereNotNull("name").count());
        assertEquals(2, db.table("users").where("id", 1).orWhereLike("name", "B%").count());
        assertEquals(2, db.table("users").where("id", 1).orWhereNotLike("name", "B%").count());
        assertEquals(2, db.table("users").where("id", 1).orWhereIn("id", List.of(2)).count());
        assertEquals(2, db.table("users").where("id", 1).orWhereNotIn("id", List.of(2)).count());
        assertEquals(3, db.table("users").where("id", 1).orWhereBetween("id", 2, 3).count());
        assertEquals(2, db.table("users").where("id", 1).orWhereNotBetween("id", 1, 2).count());
        assertEquals(2, db.table("users").where("id", 1).orWhere(g -> g.where("id", 2)).count());
        assertEquals(3, db.table("users").where("id", 0).orWhereColumn("id", "=", "id").count());
        assertEquals(3, db.table("users").where("id", 0).orWhereExists(db.table("users")).count());
        assertEquals(3, db.table("users").where("id", 0).orWhereNotExists(db.table("users").where("id", 0)).count());
        assertEquals(2, db.table("users").where("id", 1).orWhereRaw("id = ?", 2).count());
        assertThrows(IllegalArgumentException.class, () -> db.table("users").where("id", ">", null));
        assertEquals(3, db.table("users").where("id", "!=", null).count());
    }
    @Test void invalidQueryShapesFailBeforeExecution() {
        var query = db.table("users");
        assertThrows(IllegalArgumentException.class, () -> query.limit(-1));
        assertThrows(IllegalArgumentException.class, () -> query.offset(-1));
        assertThrows(IllegalArgumentException.class, () -> query.select());
        assertThrows(IllegalArgumentException.class, () -> query.paginate(0, 2));
        assertThrows(IllegalArgumentException.class, () -> query.simplePaginate(1, 0, User.class));
        assertThrows(IllegalArgumentException.class, () -> query.chunk(1, User.class, rows -> {}));
        assertThrows(IllegalStateException.class, () -> query.orderBy("id").limit(1).chunk(1, User.class, rows -> {}));
        assertThrows(IllegalStateException.class, () -> query.distinct().sum("id"));
        assertThrows(IllegalStateException.class, () -> query.select("id").allowAll().delete());
        assertThrows(IllegalStateException.class, () -> query.where("id", 1).insert(Map.of("name", "x")));
        assertThrows(IllegalStateException.class, () -> db.table("users as u").allowAll().delete());
        assertThrows(IllegalArgumentException.class, () -> query.where("id", 1).update(Map.of()));
        assertThrows(IllegalArgumentException.class, () -> query.union(query.limit(1)));
        assertThrows(IllegalArgumentException.class, () -> query.join("users as b", on -> on));
        assertThrows(IllegalArgumentException.class, () -> query.with("x", query).with("x", query));
        assertThrows(IllegalArgumentException.class, () -> query.insertBatch(List.of(Map.of("name", "x"), Map.of("id", 4))));
        assertThrows(MappingException.class, () -> query.insert(new User(4, "D"), "unknown"));
        assertThrows(RecordNotFoundException.class, () -> query.findOrFail(999, User.class));
        assertEquals("C", query.orderByDesc("id").firstOrFail(User.class).name());
        assertEquals(3, query.latest().count()); assertEquals(3, query.oldest().count());
        assertEquals(2, query.orderBy("id").offset(1).get().size());
        assertEquals(3, query.leftJoin("users as b", "users.id", "b.id").select("users.id").count());
        assertEquals(9, query.crossJoin("users as b").select("users.id").count());
        assertThrows(UnsupportedDialectException.class, () -> query.rightJoin("users as b", "users.id", "b.id"));
    }
    enum State { ACTIVE }
    @Test void strictScalarConversionsAndDetachedRows() {
        assertEquals((byte) 12, TypeConverter.convert("12", byte.class));
        assertEquals((short) 12, TypeConverter.convert("12", short.class));
        assertEquals(12F, TypeConverter.convert("12", float.class));
        assertEquals(12D, TypeConverter.convert("12", double.class));
        assertEquals('x', TypeConverter.convert("x", char.class));
        assertEquals(State.ACTIVE, TypeConverter.convert("ACTIVE", State.class));
        assertEquals(LocalDate.of(2026, 1, 1), TypeConverter.convert("2026-01-01", LocalDate.class));
        assertEquals(LocalTime.NOON, TypeConverter.convert("12:00:00", LocalTime.class));
        assertEquals(LocalDateTime.of(2026, 1, 1, 12, 0), TypeConverter.convert("2026-01-01 12:00:00", LocalDateTime.class));
        assertEquals(Instant.EPOCH, TypeConverter.convert("1970-01-01T00:00:00Z", Instant.class));
        assertEquals(OffsetDateTime.parse("2026-01-01T12:00:00Z"), TypeConverter.convert("2026-01-01T12:00:00Z", OffsetDateTime.class));
        assertThrows(MappingException.class, () -> TypeConverter.convert("1e999", Double.class));
        assertThrows(MappingException.class, () -> TypeConverter.convert("1e999", Float.class));
        assertThrows(MappingException.class, () -> TypeConverter.convert("xx", Character.class));
        assertThrows(MappingException.class, () -> TypeConverter.convert("UNKNOWN", State.class));
        assertThrows(MappingException.class, () -> TypeConverter.convert("x", byte[].class));
        var row = new Row(Map.of("id", 1, "active", 1, "created_at", "2026-01-01T12:00:00"));
        assertEquals(1L, row.getLong("ID")); assertTrue(row.getBoolean("active"));
        assertEquals(12, row.getLocalDateTime("created_at").getHour());
        assertThrows(MappingException.class, () -> row.getString("missing"));
        assertThrows(MappingException.class, () -> db.table("users").get(Integer.class));
    }
    @Test void observersReceiveNoBindingsAndCannotBreakQueries() {
        var source = new SQLiteDataSource(); source.setUrl("jdbc:sqlite:" + directory.resolve("observed.db"));
        var events = new ArrayList<QueryListener.QueryEvent>();
        var config = new JqlConfig(JqlConfig.ExecutionPolicy.VIRTUAL, 1, 2, null, event -> { events.add(event); throw new IllegalStateException("observer"); });
        try (var observed = Jql.connect(source, config)) {
            assertEquals("secret", observed.query("SELECT ?", "secret").get(String.class).getFirst());
            assertThrows(QueryException.class, () -> observed.query("INVALID SQL").get());
        }
        assertEquals(2, events.size()); assertEquals("SELECT ?", events.getFirst().sql());
        assertEquals(1, events.getFirst().rows()); assertTrue(events.getLast().failed());
        assertTrue(events.getFirst().executionNanos() > 0); assertTrue(events.getFirst().acquisitionNanos() > 0);
    }
    @Test void scalarPaginationPreservesSqlNulls() {
        db.table("users").where("id", 1).update().set("name", null).execute();
        var query = db.table("users").select("name").orderBy("id");
        assertNull(query.paginate(1, 2, String.class).items().getFirst());
        assertNull(query.simplePaginate(1, 2, String.class).items().getFirst());
        assertTrue(query.simplePaginate(1, 2, String.class).hasNext());
    }

}
