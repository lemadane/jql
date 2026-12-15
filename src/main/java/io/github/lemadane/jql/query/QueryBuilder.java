package io.github.lemadane.jql.query;

import io.github.lemadane.jql.Jql;
import io.github.lemadane.jql.compiler.CompiledQuery;
import io.github.lemadane.jql.dialect.SqlDialect;
import io.github.lemadane.jql.exception.*;
import io.github.lemadane.jql.mapping.*;
import io.github.lemadane.jql.pagination.Page;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.*;
import java.util.stream.Collectors;

/** Immutable fluent query. Terminal methods leave the original query unchanged. */
public final class QueryBuilder {
    private final Jql db;
    private final String table;
    private final String tableInput;
    private List<String> columns = List.of("*");
    private ConditionBuilder conditions;
    private ConditionBuilder having;
    private List<String> orders = List.of();
    private List<String> groups = List.of();
    private List<CompiledQuery> joins = List.of();
    private Map<String, CompiledQuery> ctes = Map.of();
    private List<CompiledQuery> unions = List.of();
    private List<Boolean> unionAll = List.of();
    private Integer limit;
    private Integer offset;
    private boolean distinct;
    private boolean allowAll;
    private String primaryKey = "id";
    /** Creates QueryBuilder with the supplied configuration or immutable values. */
    public QueryBuilder(Jql db, String table) {
        this.db = db;
        if (table.contains("*")) throw new IllegalArgumentException("Table names cannot contain wildcards");
        this.table = db.dialect().tableIdentifier(table);
        this.tableInput = table;
        conditions = new ConditionBuilder(db.dialect());
        having = new ConditionBuilder(db.dialect());
    }
    private QueryBuilder(QueryBuilder source) {
        db = source.db; table = source.table; tableInput = source.tableInput; columns = source.columns;
        conditions = source.conditions; having = source.having; orders = source.orders;
        groups = source.groups; joins = source.joins; ctes = source.ctes; unions = source.unions; unionAll = source.unionAll;
        limit = source.limit; offset = source.offset; distinct = source.distinct;
        allowAll = source.allowAll; primaryKey = source.primaryKey;
    }
    private QueryBuilder copy(Consumer<QueryBuilder> change) {
        QueryBuilder result = new QueryBuilder(this);
        change.accept(result);
        return result;
    }
    private static <T> List<T> append(List<T> source, T item) {
        var result = new ArrayList<>(source); result.add(item); return List.copyOf(result);
    }
    private QueryBuilder conditions(UnaryOperator<ConditionBuilder> change) { return copy(q -> q.conditions = change.apply(conditions)); }
    /** Adds a bound comparison or nested predicate group. */
    public QueryBuilder where(String column, Object value) { return conditions(c -> c.where(column, value)); }
    /** Adds a bound comparison or nested predicate group. */
    public QueryBuilder where(String column, String operator, Object value) { return conditions(c -> c.where(column, operator, value)); }
    /** Adds an OR comparison or nested predicate group. */
    public QueryBuilder orWhere(String column, Object value) { return conditions(c -> c.orWhere(column, value)); }
    /** Adds an OR comparison or nested predicate group. */
    public QueryBuilder orWhere(String column, String operator, Object value) { return conditions(c -> c.orWhere(column, operator, value)); }
    /** Adds a bound inequality, translating null to IS NOT NULL. */
    public QueryBuilder whereNot(String column, Object value) { return conditions(c -> c.whereNot(column, value)); }
    /** Adds an OR inequality predicate. */
    public QueryBuilder orWhereNot(String column, Object value) { return conditions(c -> c.orWhereNot(column, value)); }
    /** Adds an IS NULL predicate. */
    public QueryBuilder whereNull(String column) { return conditions(c -> c.whereNull(column)); }
    /** Adds an IS NOT NULL predicate. */
    public QueryBuilder whereNotNull(String column) { return conditions(c -> c.whereNotNull(column)); }
    /** Adds an OR Null predicate with the same validation as its AND variant. */
    public QueryBuilder orWhereNull(String column) { return conditions(c -> c.orWhereNull(column)); }
    /** Adds an OR NotNull predicate with the same validation as its AND variant. */
    public QueryBuilder orWhereNotNull(String column) { return conditions(c -> c.orWhereNotNull(column)); }
    /** Adds a bound LIKE pattern predicate. */
    public QueryBuilder whereLike(String column, String value) { return conditions(c -> c.whereLike(column, value)); }
    /** Adds a bound NOT LIKE pattern predicate. */
    public QueryBuilder whereNotLike(String column, String value) { return conditions(c -> c.whereNotLike(column, value)); }
    /** Adds an OR Like predicate with the same validation as its AND variant. */
    public QueryBuilder orWhereLike(String column, String value) { return conditions(c -> c.orWhereLike(column, value)); }
    /** Adds an OR NotLike predicate with the same validation as its AND variant. */
    public QueryBuilder orWhereNotLike(String column, String value) { return conditions(c -> c.orWhereNotLike(column, value)); }
    /** Adds an IN predicate; an empty collection matches no rows. */
    public QueryBuilder whereIn(String column, Collection<?> values) { return conditions(c -> c.whereIn(column, values)); }
    /** Adds a NOT IN predicate; an empty collection matches all rows. */
    public QueryBuilder whereNotIn(String column, Collection<?> values) { return conditions(c -> c.whereNotIn(column, values)); }
    /** Adds an OR In predicate with the same validation as its AND variant. */
    public QueryBuilder orWhereIn(String column, Collection<?> values) { return conditions(c -> c.orWhereIn(column, values)); }
    /** Adds an OR NotIn predicate with the same validation as its AND variant. */
    public QueryBuilder orWhereNotIn(String column, Collection<?> values) { return conditions(c -> c.orWhereNotIn(column, values)); }
    /** Adds an inclusive bound range predicate. */
    public QueryBuilder whereBetween(String column, Object low, Object high) { return conditions(c -> c.whereBetween(column, low, high)); }
    /** Adds an excluded inclusive range predicate. */
    public QueryBuilder whereNotBetween(String column, Object low, Object high) { return conditions(c -> c.whereNotBetween(column, low, high)); }
    /** Adds an OR Between predicate with the same validation as its AND variant. */
    public QueryBuilder orWhereBetween(String column, Object low, Object high) { return conditions(c -> c.orWhereBetween(column, low, high)); }
    /** Adds an OR NotBetween predicate with the same validation as its AND variant. */
    public QueryBuilder orWhereNotBetween(String column, Object low, Object high) { return conditions(c -> c.orWhereNotBetween(column, low, high)); }
    /** Adds a bound comparison or nested predicate group. */
    public QueryBuilder where(UnaryOperator<ConditionBuilder> callback) { return conditions(c -> c.where(callback)); }
    /** Adds an OR comparison or nested predicate group. */
    public QueryBuilder orWhere(UnaryOperator<ConditionBuilder> callback) { return conditions(c -> c.orWhere(callback)); }
    /** Compares validated column identifiers without binding them as values. */
    public QueryBuilder whereColumn(String left, String right) { return conditions(c -> c.whereColumn(left, right)); }
    /** Compares validated column identifiers without binding them as values. */
    public QueryBuilder whereColumn(String left, String operator, String right) { return conditions(c -> c.whereColumn(left, operator, right)); }
    /** Adds an OR Column predicate with the same validation as its AND variant. */
    public QueryBuilder orWhereColumn(String left, String operator, String right) { return conditions(c -> c.orWhereColumn(left, operator, right)); }
    /** Adds a correlated or uncorrelated EXISTS subquery. */
    public QueryBuilder whereExists(QueryBuilder query) { return conditions(c -> c.whereExists(query)); }
    /** Adds a NOT EXISTS subquery. */
    public QueryBuilder whereNotExists(QueryBuilder query) { return conditions(c -> c.whereNotExists(query)); }
    /** Adds an OR Exists predicate with the same validation as its AND variant. */
    public QueryBuilder orWhereExists(QueryBuilder query) { return conditions(c -> c.orWhereExists(query)); }
    /** Adds an OR NotExists predicate with the same validation as its AND variant. */
    public QueryBuilder orWhereNotExists(QueryBuilder query) { return conditions(c -> c.orWhereNotExists(query)); }
    /** Adds developer-controlled SQL with ordered bound values. */
    public QueryBuilder whereRaw(String sql, Object... values) { return conditions(c -> c.whereRaw(sql, values)); }
    /** Adds an OR Raw predicate with the same validation as its AND variant. */
    public QueryBuilder orWhereRaw(String sql, Object... values) { return conditions(c -> c.orWhereRaw(sql, values)); }
    /** Selects validated columns and optional AS aliases. */
    public QueryBuilder select(String... columns) {
        if (columns.length == 0) throw new IllegalArgumentException("Select requires columns");
        var quoted = Arrays.stream(columns).map(db.dialect()::identifier).toList();
        return copy(q -> q.columns = quoted);
    }
    /** Eliminates duplicate selected rows. */
    public QueryBuilder distinct() { return copy(q -> q.distinct = true); }
    /** Selects the unique primary key used by find, generated keys and cursor pagination. */
    public QueryBuilder primaryKey(String key) { db.dialect().name(key); return copy(q -> q.primaryKey = key); }
    /** Adds a validated ascending or descending sort column. */
    public QueryBuilder orderBy(String column) { return orderBy(column, "asc"); }
    /** Adds a validated ascending or descending sort column. */
    public QueryBuilder orderBy(String column, String direction) {
        String dir = direction.toUpperCase(Locale.ROOT);
        if (!Set.of("ASC", "DESC").contains(dir)) throw new IllegalArgumentException("Invalid order direction");
        String order = db.dialect().name(column) + " " + dir;
        return copy(q -> q.orders = append(orders, order));
    }
    /** Adds descending ordering. */
    public QueryBuilder orderByDesc(String column) { return orderBy(column, "desc"); }
    /** Orders descending, using created_at when no column is supplied. */
    public QueryBuilder latest() { return latest("created_at"); }
    /** Orders descending, using created_at when no column is supplied. */
    public QueryBuilder latest(String column) { return orderByDesc(column); }
    /** Orders ascending, using created_at when no column is supplied. */
    public QueryBuilder oldest() { return oldest("created_at"); }
    /** Orders ascending, using created_at when no column is supplied. */
    public QueryBuilder oldest(String column) { return orderBy(column); }
    /** Limits returned rows; negative limits are rejected. */
    public QueryBuilder limit(int count) {
        if (count < 0) throw new IllegalArgumentException("Negative limit");
        return copy(q -> q.limit = count);
    }
    /** Skips a nonnegative number of rows. */
    public QueryBuilder offset(int count) {
        if (count < 0) throw new IllegalArgumentException("Negative offset");
        return copy(q -> q.offset = count);
    }
    /** Groups by validated column identifiers. */
    public QueryBuilder groupBy(String... columns) {
        var names = Arrays.stream(columns).map(db.dialect()::name).toList();
        return copy(q -> { var all = new ArrayList<>(groups); all.addAll(names); q.groups = List.copyOf(all); });
    }
    /** Adds a bound HAVING comparison. */
    public QueryBuilder having(String column, String operator, Object value) {
        return copy(q -> q.having = having.where(column, operator, value));
    }
    /** Adds explicit developer-controlled HAVING SQL with bindings. */
    public QueryBuilder havingRaw(String sql, Object... values) { return copy(q -> q.having = having.whereRaw(sql, values)); }
    private QueryBuilder joinType(String type, String table, String left, String operator, String right) {
        db.dialect().requireJoin(type);
        String sql = type + " JOIN " + db.dialect().tableIdentifier(table);
        if (!type.equals("CROSS")) sql += " ON " + db.dialect().name(left) + " " + SqlDialect.operator(operator) + " " + db.dialect().name(right);
        String join = sql;
        return copy(q -> q.joins = append(joins, new CompiledQuery(join, List.of())));
    }
    /** Adds an inner join. */
    public QueryBuilder join(String table, String left, String right) { return innerJoin(table, left, right); }
    /** Adds an inner join comparing two columns. */
    public QueryBuilder innerJoin(String table, String left, String right) { return joinType("INNER", table, left, "=", right); }
    /** Adds a left outer join. */
    public QueryBuilder leftJoin(String table, String left, String right) { return joinType("LEFT", table, left, "=", right); }
    /** Adds a right outer join if enabled by the dialect. */
    public QueryBuilder rightJoin(String table, String left, String right) { return joinType("RIGHT", table, left, "=", right); }
    /** Adds a full outer join if enabled by the dialect. */
    public QueryBuilder fullJoin(String table, String left, String right) { return joinType("FULL", table, left, "=", right); }
    /** Adds a Cartesian join. */
    public QueryBuilder crossJoin(String table) { return joinType("CROSS", table, null, null, null); }
    /** Adds a named common table expression; definitions retain their parameter order. */
    public QueryBuilder with(String name, QueryBuilder query) {
        db.dialect().name(name);
        if (ctes.containsKey(name)) throw new IllegalArgumentException("Duplicate CTE name");
        return copy(q -> { var all = new LinkedHashMap<>(ctes); all.put(name, query.compile()); q.ctes = Collections.unmodifiableMap(all); });
    }
    /** Adds an inner join whose predicate may compare columns or bind values. */
    public QueryBuilder join(String table, UnaryOperator<ConditionBuilder> predicate) {
        var on = Objects.requireNonNull(predicate.apply(new ConditionBuilder(db.dialect())));
        if (on.sql().isEmpty()) throw new IllegalArgumentException("Join requires a predicate");
        var join = new CompiledQuery("INNER JOIN " + db.dialect().tableIdentifier(table) + " ON " + on.sql(), on.bindings());
        return copy(q -> q.joins = append(joins, join));
    }
    /** Combines results while removing duplicates. */
    public QueryBuilder union(QueryBuilder query) { return union(query, false); }
    /** Combines results while preserving duplicates. */
    public QueryBuilder unionAll(QueryBuilder query) { return union(query, true); }
    private QueryBuilder union(QueryBuilder query, boolean all) {
        if (!query.ctes.isEmpty()) throw new IllegalArgumentException("Define union CTEs on the outer query");
        if (!query.orders.isEmpty() || query.limit != null || query.offset != null)
            throw new IllegalArgumentException("Union branches cannot have local ordering or pagination");
        if (db.dialect() != query.db.dialect()) throw new IllegalArgumentException("Union dialect mismatch");
        return copy(q -> { q.unions = append(unions, query.compile()); q.unionAll = append(unionAll, all); });
    }
    /** Explicitly permits an unrestricted update or delete. */
    public QueryBuilder allowAll() { return copy(q -> q.allowAll = true); }
    private String fromWhere() {
        return " FROM " + table + (joins.isEmpty() ? "" : " " + joins.stream().map(CompiledQuery::sql).collect(Collectors.joining(" ")))
                + (conditions.sql().isEmpty() ? "" : " WHERE " + conditions.sql());
    }
    /** Compiles SQL and ordered bindings without opening a JDBC connection. */
    public CompiledQuery compile() {
        String sql = "SELECT " + (distinct ? "DISTINCT " : "") + String.join(", ", columns) + fromWhere();
        var values = new ArrayList<Object>();
        for (var cte : ctes.values()) values.addAll(cte.bindings());
        for (var join : joins) values.addAll(join.bindings());
        values.addAll(conditions.bindings());
        if (!ctes.isEmpty()) {
            String prefix = ctes.entrySet().stream().map(e -> db.dialect().name(e.getKey()) + " AS (" + e.getValue().sql() + ")").collect(Collectors.joining(", "));
            sql = "WITH " + prefix + " " + sql;
        }
        if (!groups.isEmpty()) sql += " GROUP BY " + String.join(", ", groups);
        if (!having.sql().isEmpty()) { sql += " HAVING " + having.sql(); values.addAll(having.bindings()); }
        for (int i = 0; i < unions.size(); i++) {
            sql += (unionAll.get(i) ? " UNION ALL " : " UNION ") + unions.get(i).sql();
            values.addAll(unions.get(i).bindings());
        }
        if (!orders.isEmpty()) sql += " ORDER BY " + String.join(", ", orders);
        sql += db.dialect().pagination(limit, offset);
        return new CompiledQuery(sql, values);
    }
    /** Returns generated SQL with parameter placeholders. */
    public String toSql() { return compile().sql(); }
    /** Returns immutable ordered bound values, which may include null. */
    public List<Object> bindings() { return compile().bindings(); }
    /** Eagerly retrieves and maps matching rows. */
    public List<Map<String, Object>> get() { return get(Row::asMap); }
    /** Eagerly retrieves and maps matching rows. */
    public <T> List<T> get(Class<T> type) { return get(row -> ObjectMapper.map(row, type)); }
    /** Eagerly retrieves and maps matching rows. */
    public <T> List<T> get(RowMapper<T> mapper) { return db.select(compile(), mapper); }
    /** Creates a sequential lazy stream; callers must close it, especially after early termination. */
    public java.util.stream.Stream<Map<String, Object>> stream() { return db.stream(compile(), Row::asMap); }
    /** Creates a sequential lazy stream; callers must close it, especially after early termination. */
    public <T> java.util.stream.Stream<T> stream(Class<T> type) { return db.stream(compile(), row -> ObjectMapper.map(row, type)); }
    /** Creates a sequential lazy stream; callers must close it, especially after early termination. */
    public <T> java.util.stream.Stream<T> stream(RowMapper<T> mapper) { return db.stream(compile(), mapper); }
    /** Returns the first matching row, or an empty Optional. */
    public Optional<Map<String, Object>> first() { return limit(1).get().stream().findFirst(); }
    /** Returns the first matching row, or an empty Optional. */
    public <T> Optional<T> first(Class<T> type) { return limit(1).get(type).stream().findFirst(); }
    /** Returns the first matching row or throws RecordNotFoundException. */
    public Map<String, Object> firstOrFail() { return first().orElseThrow(() -> new RecordNotFoundException("No matching record")); }
    /** Returns the first matching row or throws RecordNotFoundException. */
    public <T> T firstOrFail(Class<T> type) { return first(type).orElseThrow(() -> new RecordNotFoundException("No matching record")); }
    /** Retrieves a row by the configured primary key. */
    public Optional<Map<String, Object>> find(Object id) { return where(primaryKey, id).first(); }
    /** Retrieves a row by the configured primary key. */
    public <T> Optional<T> find(Object id, Class<T> type) { return where(primaryKey, id).first(type); }
    /** Retrieves a required row by primary key. */
    public <T> T findOrFail(Object id, Class<T> type) { return where(primaryKey, id).firstOrFail(type); }
    /** Retrieves a scalar; missing rows and SQL NULL both yield an empty Optional. */
    public Optional<Object> value(String column) { return value(column, Object.class); }
    /** Retrieves a scalar; missing rows and SQL NULL both yield an empty Optional. */
    public <T> Optional<T> value(String column, Class<T> type) {
        var rows = select(column).limit(1).get(row -> TypeConverter.convert(row.asMap().values().iterator().next(), type));
        return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(rows.getFirst());
    }
    /** Retrieves one column, preserving SQL NULL values in the list. */
    public List<Object> pluck(String column) { return pluck(column, Object.class); }
    /** Retrieves one column, preserving SQL NULL values in the list. */
    public <T> List<T> pluck(String column, Class<T> type) {
        return select(column).get(row -> TypeConverter.convert(row.asMap().values().iterator().next(), type));
    }
    /** Counts the unpaginated result, including grouped/distinct/union result semantics. */
    public long count() {
        var source = copy(q -> { q.orders = List.of(); q.limit = null; q.offset = null; }).compile();
        return db.select(new CompiledQuery("SELECT COUNT(*) AS aggregate FROM (" + source.sql() + ") jql_count", source.bindings()),
                row -> row.get("aggregate", Long.class)).getFirst();
    }
    private <T> Optional<T> aggregate(String function, String column, Class<T> type) {
        if (!groups.isEmpty() || !having.sql().isEmpty() || !unions.isEmpty() || distinct)
            throw new IllegalStateException("Scalar aggregates require an ungrouped, non-distinct query without unions");
        var aggregate = copy(q -> {
            q.columns = List.of(function + "(" + db.dialect().name(column) + ") AS aggregate");
            q.orders = List.of(); q.limit = null; q.offset = null;
        }).compile();
        return Optional.ofNullable(db.select(aggregate, row -> row.get("aggregate", type)).getFirst());
    }
    /** SQL NULL aggregates return Optional.empty(), including an empty SUM. */
    public Optional<BigDecimal> sum(String column) { return sum(column, BigDecimal.class); }
    /** Returns the sum, or an empty Optional for SQL NULL. */
    public <T> Optional<T> sum(String column, Class<T> type) { return aggregate("SUM", column, type); }
    /** Returns the average, or an empty Optional for SQL NULL. */
    public Optional<BigDecimal> avg(String column) { return avg(column, BigDecimal.class); }
    /** Returns the average, or an empty Optional for SQL NULL. */
    public <T> Optional<T> avg(String column, Class<T> type) { return aggregate("AVG", column, type); }
    /** Returns the minimum, or an empty Optional for SQL NULL. */
    public Optional<Object> min(String column) { return min(column, Object.class); }
    /** Returns the minimum, or an empty Optional for SQL NULL. */
    public <T> Optional<T> min(String column, Class<T> type) { return aggregate("MIN", column, type); }
    /** Returns the maximum, or an empty Optional for SQL NULL. */
    public Optional<Object> max(String column) { return max(column, Object.class); }
    /** Returns the maximum, or an empty Optional for SQL NULL. */
    public <T> Optional<T> max(String column, Class<T> type) { return aggregate("MAX", column, type); }
    /** Tests whether the result contains any rows. */
    public boolean exists() {
        var query = compile();
        return db.select(new CompiledQuery("SELECT EXISTS (" + query.sql() + ") AS present", query.bindings()),
                row -> row.get("present", Boolean.class)).getFirst();
    }
    /** Tests whether the result is empty. */
    public boolean doesntExist() { return !exists(); }
    /** Fetches a one-based offset page and a separate unpaginated total count. */
    public Page<Map<String, Object>> paginate(int page, int perPage) { return paginateMapped(page, perPage, Row::asMap); }
    /** Fetches a one-based offset page and a separate unpaginated total count. */
    public <T> Page<T> paginate(int page, int perPage, Class<T> type) { return paginateMapped(page, perPage, row -> ObjectMapper.map(row, type)); }
    private <T> Page<T> paginateMapped(int page, int perPage, RowMapper<T> mapper) {
        if (page < 1 || perPage < 1) throw new IllegalArgumentException("Page and perPage must be positive");
        int start = Math.multiplyExact(page - 1, perPage);
        long total = count();
        return new Page<>(limit(perPage).offset(start).get(mapper), total, page, perPage);
    }
    /** Processes ordered offset chunks; callbacks run synchronously. */
    public <T> void chunk(int size, Class<T> type, Consumer<List<T>> callback) {
        if (size < 1 || orders.isEmpty()) throw new IllegalArgumentException("Chunk requires positive size and deterministic ordering");
        if (limit != null || offset != null) throw new IllegalStateException("Chunk does not accept existing pagination");
        for (int start = 0;; start = Math.addExact(start, size)) {
            var rows = limit(size).offset(start).get(type);
            if (rows.isEmpty()) break;
            callback.accept(rows);
            if (rows.size() < size) break;
        }
    }
    /** Offset pagination without counting; fetches at most perPage + 1 rows. */
    public <T> io.github.lemadane.jql.pagination.SimplePage<T> simplePaginate(int page, int perPage, Class<T> type) {
        if (page < 1 || perPage < 1) throw new IllegalArgumentException("Positive page and size required");
        var rows = limit(Math.addExact(perPage, 1)).offset(Math.multiplyExact(page - 1, perPage)).get(type);
        boolean more = rows.size() > perPage;
        return new io.github.lemadane.jql.pagination.SimplePage<>(more ? rows.subList(0, perPage) : rows, page, perPage, more);
    }
    /** Keyset pagination on a unique, non-null primary key, always in ascending order. */
    public <T> io.github.lemadane.jql.pagination.CursorPage<T> cursorPaginate(int perPage, Object after, Class<T> type) {
        if (perPage < 1) throw new IllegalArgumentException("Positive page size required");
        String keyOrder = db.dialect().name(primaryKey) + " ASC";
        if ((!orders.isEmpty() && !orders.equals(List.of(keyOrder))) || !joins.isEmpty() || !groups.isEmpty()
                || !having.sql().isEmpty() || !unions.isEmpty() || distinct || limit != null || offset != null)
            throw new IllegalStateException("Cursor pagination requires an unpaginated primary-key-ordered table query");
        QueryBuilder query = orders.isEmpty() ? orderBy(primaryKey) : this;
        if (after != null) query = query.where(primaryKey, ">", after);
        List<Row> rows = query.limit(Math.addExact(perPage, 1)).get(row -> row);
        boolean more = rows.size() > perPage;
        var selected = more ? rows.subList(0, perPage) : rows;
        Optional<Object> cursor = Optional.empty();
        for (Row row : selected) {
            if (row.get(primaryKey, Object.class) == null) throw new MappingException("Cursor primary key cannot be null");
        }
        if (more) cursor = Optional.of(selected.getLast().get(primaryKey, Object.class));
        var items = selected.stream().map(row -> ObjectMapper.map(row, type)).toList();
        return new io.github.lemadane.jql.pagination.CursorPage<>(items, cursor, more);
    }
    /** Processes ascending primary-key chunks without offset drift when prior rows are modified. */
    public <T> void chunkById(int size, Class<T> type, Consumer<List<T>> callback) {
        Object cursor = null;
        do {
            var page = cursorPaginate(size, cursor, type);
            if (!page.items().isEmpty()) callback.accept(page.items());
            if (!page.hasNext()) return;
            cursor = page.nextCursor().orElseThrow();
        } while (true);
    }
    /** Inserts supplied fields, or starts a fluent insert when called without values. */
    public WriteBuilder insert() { return new WriteBuilder(this, true); }
    /** Updates explicitly selected fields, or starts a fluent update. */
    public WriteBuilder update() { return new WriteBuilder(this, false); }
    private void writeShape() {
        if (!ctes.isEmpty() || !joins.isEmpty() || !groups.isEmpty() || !having.sql().isEmpty() || !unions.isEmpty()
                || limit != null || offset != null || !orders.isEmpty() || distinct || !columns.equals(List.of("*")))
            throw new IllegalStateException("Write queries cannot include SELECT-only clauses");
        if (tableInput.matches("(?is).*\\s+as\\s+.*")) throw new IllegalStateException("Writes do not support aliased tables");
    }
    private CompiledQuery insertQuery(Map<String, Object> values) {
        writeShape();
        if (!conditions.sql().isEmpty()) throw new IllegalStateException("INSERT cannot have WHERE conditions");
        if (values.isEmpty()) {
            String sql = db.dialect().defaultInsert(tableInput);
            return new CompiledQuery(sql, List.of());
        }
        String names = values.keySet().stream().map(db.dialect()::name).collect(Collectors.joining(", "));
        String placeholders = String.join(", ", Collections.nCopies(values.size(), "?"));
        return new CompiledQuery("INSERT INTO " + table + " (" + names + ") VALUES (" + placeholders + ")", new ArrayList<>(values.values()));
    }
    /** Inserts supplied fields, or starts a fluent insert when called without values. */
    public int insert(Object values, String... fields) { return db.update(insertQuery(ObjectMapper.values(values, fields))); }
    /** Inserts a row and converts its generated primary key to the requested type. */
    public <T> T insertGetId(Object values, Class<T> type) { return db.insertKey(insertQuery(ObjectMapper.values(values)), primaryKey, type); }
    /** Atomically inserts same-column rows using JDBC batching. */
    public int[] insertBatch(Collection<?> rows) {
        var queries = new ArrayList<CompiledQuery>();
        List<String> columns = null;
        for (Object row : rows) {
            var values = ObjectMapper.values(row);
            if (columns == null) columns = List.copyOf(values.keySet());
            if (!values.keySet().equals(new HashSet<>(columns))) throw new IllegalArgumentException("Batch rows must have identical columns");
            var ordered = new LinkedHashMap<String, Object>();
            for (String name : columns) ordered.put(name, values.get(name));
            queries.add(insertQuery(ordered));
        }
        return db.batch(queries);
    }
    /** Ignores conflicts using dialect syntax; MySQL INSERT IGNORE may also downgrade other errors. */
    public int insertOrIgnore(Object source) {
        var query = insertQuery(ObjectMapper.values(source));
        return db.insertOrIgnore(query);
    }
    /** Inserts or updates explicit columns when a unique constraint conflicts. MySQL uses any unique key. */
    public int upsert(Object source, List<String> conflictColumns, List<String> updateColumns) {
        var values = ObjectMapper.values(source);
        for (String name : updateColumns) if (!values.containsKey(name)) throw new IllegalArgumentException("Upsert update column is absent: " + name);
        var query = insertQuery(values);
        return db.update(new CompiledQuery(db.dialect().upsert(query.sql(), conflictColumns, updateColumns), query.bindings()));
    }
    private void guard() {
        writeShape();
        if (!allowAll && !conditions.restricted())
            throw new IllegalStateException("Unrestricted modification requires allowAll(); raw/constant-true predicates do not authorize writes");
    }
    /** Updates explicitly selected fields, or starts a fluent update. */
    public int update(Object source, String... fields) {
        guard();
        var values = ObjectMapper.values(source, fields);
        if (values.isEmpty()) throw new IllegalArgumentException("UPDATE needs at least one field");
        String assignments = values.keySet().stream().map(name -> db.dialect().name(name) + " = ?").collect(Collectors.joining(", "));
        var bindings = new ArrayList<>(values.values()); bindings.addAll(conditions.bindings());
        return db.update(new CompiledQuery("UPDATE " + table + " SET " + assignments + whereSql(), bindings));
    }
    private String whereSql() { return conditions.sql().isEmpty() ? "" : " WHERE " + conditions.sql(); }
    /** Atomically adds a bound amount in SQL. */
    public int increment(String column, Number amount) { return arithmetic(column, "+", amount); }
    /** Atomically subtracts a bound amount in SQL. */
    public int decrement(String column, Number amount) { return arithmetic(column, "-", amount); }
    private int arithmetic(String column, String operator, Number amount) {
        guard(); Objects.requireNonNull(amount);
        String name = db.dialect().name(column);
        var bindings = new ArrayList<Object>(); bindings.add(amount); bindings.addAll(conditions.bindings());
        return db.update(new CompiledQuery("UPDATE " + table + " SET " + name + " = " + name + " " + operator + " ?" + whereSql(), bindings));
    }
    /** Deletes matching rows, subject to the unrestricted-write guard. */
    public int delete() {
        guard();
        return db.update(new CompiledQuery("DELETE FROM " + table + whereSql(), conditions.bindings()));
    }
}
