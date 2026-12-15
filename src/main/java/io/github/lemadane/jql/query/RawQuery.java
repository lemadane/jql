package io.github.lemadane.jql.query;

import io.github.lemadane.jql.Jql;
import io.github.lemadane.jql.compiler.CompiledQuery;
import io.github.lemadane.jql.mapping.*;
import java.util.*;

/** Explicit trusted SQL with bound values. */
public final class RawQuery {
    private final Jql db;
    private final CompiledQuery query;
    /** Creates RawQuery with the supplied configuration or immutable values. */
    public RawQuery(Jql db, CompiledQuery query) { this.db = db; this.query = query; }
    /** Eagerly retrieves and maps matching rows. */
    public List<Map<String, Object>> get() { return get(Row::asMap); }
    /** Eagerly retrieves and maps matching rows. */
    public <T> List<T> get(Class<T> type) { return get(row -> ObjectMapper.map(row, type)); }
    /** Eagerly retrieves and maps matching rows. */
    public <T> List<T> get(RowMapper<T> mapper) { return db.select(query, mapper); }
    /** Returns generated SQL with parameter placeholders. */
    public String toSql() { return query.sql(); }
    /** Returns immutable ordered bound values, which may include null. */
    public List<Object> bindings() { return query.bindings(); }
}
