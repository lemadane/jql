package io.github.lemadane.jql;

import io.github.lemadane.jql.ai.AgentQueryGateway;
import io.github.lemadane.jql.ai.AgentQueryGateway.*;
import io.github.lemadane.jql.dialect.SqlDialect;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AgentQueryGatewayTest {
    @TempDir Path directory;
    Jql db;
    List<AuditEvent> events;
    AgentQueryGateway gateway;

    @BeforeEach void open() {
        db = Jql.connect("jdbc:sqlite:" + directory.resolve("agent.db"));
        db.execute("CREATE TABLE users (id INTEGER PRIMARY KEY, name TEXT, tenant_id INTEGER, secret TEXT)");
        db.execute("INSERT INTO users VALUES (1, 'Alice', 7, 'private'), (2, 'Bob', 8, 'private'), (3, NULL, 7, 'private')");
        events = new ArrayList<>();
        gateway = new AgentQueryGateway(db, Map.of("users", new TablePolicy(
                Set.of("id", "name"), Map.of("tenant_id", 7))), 2, events::add);
    }
    @AfterEach void close() { db.close(); }
    ReadRequest request(String table, List<String> columns, Map<String, Object> filters, int limit) {
        return new ReadRequest(table, columns, filters, limit);
    }
    ReadRequest read() { return request("users", List.of("id", "name"), Map.of(), 2); }

    @Test void discoversOnlyAllowedSchemaAndEnforcesTenantAndRowLimits() {
        assertEquals(Map.of("users", Set.of("id", "name")), gateway.discover());
        assertThrows(UnsupportedOperationException.class, () -> gateway.discover().clear());
        var rows = gateway.select(read());
        assertEquals(Set.of(1L, 3L), rows.stream().map(row -> ((Number) row.get("id")).longValue()).collect(java.util.stream.Collectors.toSet()));
        assertTrue(rows.stream().allMatch(row -> row.keySet().equals(Set.of("id", "name"))));
        assertEquals(1, gateway.select(request("users", List.of("id"), Map.of(), 1)).size());
        assertEquals(Outcome.SUCCESS, events.getLast().outcome());
        assertEquals(1, events.getLast().rowCount());
        var nullFilter = new HashMap<String, Object>(); nullFilter.put("name", null);
        assertEquals(1, gateway.select(request("users", List.of("id"), nullFilter, 2)).size());
    }

    @Test void rejectsUnauthorizedAndInjectionShapesWithAudit() {
        for (var bad : List.of(
                request("users; DROP TABLE users", List.of("id"), Map.of(), 1),
                request("users AS u", List.of("id"), Map.of(), 1),
                request("users", List.of("*"), Map.of(), 1),
                request("users", List.of("secret"), Map.of(), 1),
                request("users", List.of("id AS secret"), Map.of(), 1),
                request("users", List.of("id"), Map.of("tenant_id", 8), 1),
                request("users", List.of("id"), Map.of("name OR 1=1", "x"), 1),
                request("users", List.of("id"), Map.of(), 0),
                request("users", List.of("id"), Map.of(), 3),
                request("users", List.of(), Map.of(), 1),
                request("users", List.of("id", "id"), Map.of(), 1))) {
            assertThrows(IllegalArgumentException.class, () -> gateway.select(bad));
            assertEquals(Outcome.REJECTED, events.getLast().outcome());
        }
        assertThrows(IllegalArgumentException.class, () -> gateway.select(null));
        assertThrows(IllegalArgumentException.class, () -> gateway.preview(request(null, List.of("id"), Map.of(), 1)));
        assertEquals(Outcome.REJECTED, events.getLast().outcome());
        assertEquals(3, db.table("users").count());
    }

    @Test void bindsHostileValuesAndDoesNotLeakThemIntoPreviewOrAudit() {
        String attack = "' OR 1=1; DROP TABLE users; --";
        var request = request("users", List.of("id"), Map.of("name", attack), 2);
        String sql = gateway.preview(request);
        assertTrue(sql.contains("?")); assertFalse(sql.contains(attack));
        assertTrue(gateway.select(request).isEmpty());
        assertFalse(events.toString().contains(attack));
        assertEquals(3, db.table("users").count());
    }

    @Test void mandatoryFiltersCannotBeOverriddenEvenWhenColumnIsReadable() {
        var scoped = new AgentQueryGateway(db, Map.of("users", new TablePolicy(
                Set.of("id", "tenant_id"), Map.of("tenant_id", 7))), 2, events::add);
        assertTrue(scoped.select(request("users", List.of("id"), Map.of("tenant_id", 8), 2)).isEmpty());
    }

    @Test void policiesAndRequestsAreSnapshotsAndRejectUnsupportedScalars() {
        var columns = new HashSet<>(Set.of("id"));
        var filters = new HashMap<String, Object>(); filters.put("id", 1);
        var policy = new TablePolicy(columns, filters);
        var read = request("users", new ArrayList<>(columns), filters, 1);
        columns.add("secret"); filters.put("id", 2);
        assertEquals(Set.of("id"), policy.columns()); assertEquals(1, read.equals().get("id"));
        assertEquals(1, policy.requiredEquals().get("id"));
        for (Object invalid : List.of(new byte[1], new Date(), Double.NaN, Float.POSITIVE_INFINITY, List.of(1)))
            assertThrows(IllegalArgumentException.class, () -> request("users", List.of("id"), Map.of("id", invalid), 1));
        assertThrows(IllegalArgumentException.class, () -> new TablePolicy(Set.of(), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new TablePolicy(Set.of("*"), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new TablePolicy(Set.of("id"), Map.of("id OR 1=1", 1)));
        assertThrows(IllegalArgumentException.class, () -> new AgentQueryGateway(db, Map.of("users AS u", policy), 2, events::add));
        assertThrows(IllegalArgumentException.class, () -> new AgentQueryGateway(db, Map.of(), 0, events::add));
    }

    @Test void failuresAreSanitizedAndAuditedAndObserverFailureDoesNotChangeResults() {
        db.execute("DROP TABLE users");
        var failure = assertThrows(IllegalStateException.class, () -> gateway.select(read()));
        assertEquals("Agent query execution failed", failure.getMessage());
        assertNull(failure.getCause());
        assertEquals(Outcome.FAILED, events.getLast().outcome());
        var noisy = new AgentQueryGateway(db, Map.of("users", new TablePolicy(Set.of("id"), Map.of())), 2,
                event -> { throw new IllegalStateException("observer"); });
        assertDoesNotThrow(noisy::discover);
        assertDoesNotThrow(() -> noisy.preview(request("users", List.of("id"), Map.of(), 1)));
    }

    @Test void previewsUseEachSupportedDialectWithoutDatabaseExecution() {
        for (var dialect : List.of(SqlDialect.SQLITE, SqlDialect.POSTGRESQL, SqlDialect.MYSQL, SqlDialect.ORACLE)) {
            var source = new SQLiteDataSource(); source.setUrl("jdbc:sqlite:" + directory.resolve("unused.db"));
            try (var rendering = Jql.connect(source, new JqlConfig(JqlConfig.ExecutionPolicy.VIRTUAL, 1, 5, dialect))) {
                var tool = new AgentQueryGateway(rendering, Map.of("users", new TablePolicy(Set.of("id"), Map.of())), 2, events::add);
                String sql = tool.preview(request("users", List.of("id"), Map.of("id", 1), 2));
                assertTrue(sql.contains("?"));
                assertTrue(sql.contains(dialect == SqlDialect.ORACLE ? "FETCH" : "LIMIT"));
            }
        }
        assertFalse(java.nio.file.Files.exists(directory.resolve("unused.db")));
    }
}
