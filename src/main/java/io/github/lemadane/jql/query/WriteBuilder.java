package io.github.lemadane.jql.query;

import java.util.*;

/** Immutable fluent insert/update values. Nulls are bound; omitted fields retain defaults. */
public final class WriteBuilder {
    private final QueryBuilder query;
    private final boolean insert;
    private final Map<String, Object> values;
    WriteBuilder(QueryBuilder query, boolean insert) { this(query, insert, Map.of()); }
    private WriteBuilder(QueryBuilder query, boolean insert, Map<String, Object> values) {
        this.query = query;
        this.insert = insert;
        this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }
    /** Returns a new fluent write with the supplied column value. */
    public WriteBuilder set(String column, Object value) {
        var copy = new LinkedHashMap<>(values);
        copy.put(column, value);
        return new WriteBuilder(query, insert, copy);
    }
    /** Executes the configured statement and returns affected rows. */
    public int execute() { return insert ? query.insert(values) : query.update(values); }
}
