package io.github.lemadane.jql.ai;

import io.github.lemadane.jql.Jql;
import io.github.lemadane.jql.query.QueryBuilder;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;
import java.util.function.Consumer;

/**
 * Restricted read interface for structured agent tools. Policies come from trusted application
 * code, never from model output. The application owns the underlying Jql instance.
 * This is not a sandbox for generated Java code or a replacement for database permissions.
 */
public final class AgentQueryGateway {
    /** Allowed columns and mandatory equality predicates (for example, a tenant identifier). */
    public record TablePolicy(Set<String> columns, Map<String, Object> requiredEquals) {
        public TablePolicy {
            columns = Set.copyOf(columns);
            if (columns.isEmpty()) throw new IllegalArgumentException("Columns are required");
            columns.forEach(AgentQueryGateway::identifier);
            requiredEquals = values(requiredEquals);
            requiredEquals.keySet().forEach(AgentQueryGateway::identifier);
        }
    }

    /** A single-table SELECT request. Filters are ANDed; null values mean IS NULL. */
    public record ReadRequest(String table, List<String> columns, Map<String, Object> equals, int limit) {
        public ReadRequest {
            columns = List.copyOf(columns);
            equals = values(equals);
        }
    }

    /** Operation performed through this gateway. */
    public enum Operation { DISCOVER, PREVIEW, SELECT }
    /** Validation rejection is distinct from a database execution failure. */
    public enum Outcome { SUCCESS, REJECTED, FAILED }
    /** Contains no SQL, bindings, row contents, request text, or exception messages. */
    public record AuditEvent(Operation operation, Outcome outcome, long elapsedNanos, int rowCount) {}

    private final Jql db;
    private final Map<String, TablePolicy> policies;
    private final int maxRows;
    private final Consumer<AuditEvent> audit;

    /** Creates a gateway for a trusted, authenticated caller's policy. The row cap must be positive. */
    public AgentQueryGateway(Jql db, Map<String, TablePolicy> policies, int maxRows,
            Consumer<AuditEvent> audit) {
        this.db = Objects.requireNonNull(db);
        this.policies = Map.copyOf(policies);
        this.policies.keySet().forEach(AgentQueryGateway::identifier);
        if (maxRows < 1) throw new IllegalArgumentException("Row cap must be positive");
        this.maxRows = maxRows;
        this.audit = Objects.requireNonNull(audit);
    }

    /** Returns only configured tables and readable columns, without hidden policy predicates. */
    public Map<String, Set<String>> discover() {
        long started = System.nanoTime();
        var catalog = new TreeMap<String, Set<String>>();
        policies.forEach((table, policy) -> catalog.put(table, policy.columns()));
        emit(Operation.DISCOVER, Outcome.SUCCESS, started, 0);
        return Collections.unmodifiableMap(catalog);
    }

    /** Validates and renders placeholder SQL without accessing the database or exposing bindings. */
    public String preview(ReadRequest request) {
        long started = System.nanoTime();
        Outcome outcome = Outcome.REJECTED;
        try {
            String sql = build(request).toSql();
            outcome = Outcome.SUCCESS;
            return sql;
        } finally { emit(Operation.PREVIEW, outcome, started, 0); }
    }

    /** Executes a bounded SELECT. Database failures are sanitized at this tool boundary. */
    public List<Map<String, Object>> select(ReadRequest request) {
        long started = System.nanoTime();
        Outcome outcome = Outcome.REJECTED;
        int rows = 0;
        try {
            QueryBuilder query = build(request);
            outcome = Outcome.FAILED;
            List<Map<String, Object>> result;
            try { result = query.get(); }
            catch (RuntimeException failure) {
                // JDBC exceptions may contain credentials, SQL or customer values.
                throw new IllegalStateException("Agent query execution failed");
            }
            rows = result.size();
            outcome = Outcome.SUCCESS;
            return result;
        } finally { emit(Operation.SELECT, outcome, started, rows); }
    }

    private QueryBuilder build(ReadRequest request) {
        if (request == null) throw new IllegalArgumentException("Request is required");
        TablePolicy policy = request.table() == null ? null : policies.get(request.table());
        if (policy == null) throw new IllegalArgumentException("Table is not allowed");
        if (request.limit() < 1 || request.limit() > maxRows)
            throw new IllegalArgumentException("Requested row limit is outside policy");
        if (request.columns().isEmpty() || request.columns().size() > policy.columns().size()
                || new HashSet<>(request.columns()).size() != request.columns().size()
                || !policy.columns().containsAll(request.columns())
                || !policy.columns().containsAll(request.equals().keySet()))
            throw new IllegalArgumentException("Columns are not allowed");
        var query = db.table(request.table()).select(request.columns().toArray(String[]::new));
        for (var entry : policy.requiredEquals().entrySet()) query = query.where(entry.getKey(), entry.getValue());
        for (var entry : request.equals().entrySet()) query = query.where(entry.getKey(), entry.getValue());
        return query.limit(request.limit());
    }

    private void emit(Operation operation, Outcome outcome, long started, int rows) {
        try { audit.accept(new AuditEvent(operation, outcome, System.nanoTime() - started, rows)); }
        catch (RuntimeException ignored) { /* Telemetry cannot change query outcomes. */ }
    }

    private static void identifier(String value) {
        if (value == null || !value.matches("[A-Za-z_][A-Za-z0-9_]*"))
            throw new IllegalArgumentException("Only simple identifiers are supported");
    }

    private static Map<String, Object> values(Map<String, Object> input) {
        var copy = new LinkedHashMap<String, Object>();
        Objects.requireNonNull(input).forEach((key, value) -> {
            if (key == null) throw new IllegalArgumentException("Filter column is required");
            if (value != null && !(value instanceof String || value instanceof Boolean
                    || value instanceof Byte || value instanceof Short || value instanceof Integer
                    || value instanceof Long || value instanceof BigInteger || value instanceof BigDecimal
                    || value instanceof Float f && Float.isFinite(f)
                    || value instanceof Double d && Double.isFinite(d)))
                throw new IllegalArgumentException("Filter values must be finite JSON scalars");
            copy.put(key, value);
        });
        return Collections.unmodifiableMap(copy);
    }
}
