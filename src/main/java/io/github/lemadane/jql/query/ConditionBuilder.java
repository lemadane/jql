package io.github.lemadane.jql.query;

import io.github.lemadane.jql.compiler.CompiledQuery;
import io.github.lemadane.jql.dialect.SqlDialect;
import java.util.*;
import java.util.function.UnaryOperator;

/** Immutable predicate group. Use the value returned by each fluent method. */
public final class ConditionBuilder {
    private final SqlDialect dialect;
    private final String sql;
    private final List<Object> bindings;
    private final boolean restricted;
    /** Creates ConditionBuilder with the supplied configuration or immutable values. */
    public ConditionBuilder(SqlDialect dialect) { this(dialect, "", List.of(), false); }
    private ConditionBuilder(SqlDialect dialect, String sql, List<Object> bindings, boolean restricted) {
        this.dialect = dialect;
        this.sql = sql;
        this.bindings = Collections.unmodifiableList(new ArrayList<>(bindings));
        this.restricted = restricted;
    }
    /** Returns the rendered SQL fragment. */
    public String sql() { return sql; }
    /** Returns immutable ordered bound values, which may include null. */
    public List<Object> bindings() { return bindings; }
    /** True only when the predicate contains a known restrictive condition. */
    public boolean restricted() { return restricted; }
    private ConditionBuilder add(boolean or, String expression, List<Object> values, boolean guard) {
        if (expression.isEmpty()) return this;
        var all = new ArrayList<>(bindings);
        all.addAll(values);
        return new ConditionBuilder(dialect, sql.isEmpty() ? expression : "(" + sql + ")" + (or ? " OR " : " AND ") + "(" + expression + ")",
                all, sql.isEmpty() ? guard : or ? restricted && guard : restricted || guard);
    }
    private ConditionBuilder comparison(boolean or, String column, String operator, Object value) {
        String name = dialect.name(column);
        String op = SqlDialect.operator(operator);
        if (value == null) {
            if (!Set.of("=", "!=", "<>").contains(op)) throw new IllegalArgumentException("NULL only supports equality comparisons");
            return add(or, name + (op.equals("=") ? " IS NULL" : " IS NOT NULL"), List.of(), true);
        }
        return add(or, name + " " + op + " ?", Collections.singletonList(value), true);
    }
    /** Adds a bound comparison or nested predicate group. */
    public ConditionBuilder where(String column, Object value) { return where(column, "=", value); }
    /** Adds a bound comparison or nested predicate group. */
    public ConditionBuilder where(String column, String operator, Object value) { return comparison(false, column, operator, value); }
    /** Adds an OR comparison or nested predicate group. */
    public ConditionBuilder orWhere(String column, Object value) { return orWhere(column, "=", value); }
    /** Adds an OR comparison or nested predicate group. */
    public ConditionBuilder orWhere(String column, String operator, Object value) { return comparison(true, column, operator, value); }
    /** Adds a bound inequality, translating null to IS NOT NULL. */
    public ConditionBuilder whereNot(String column, Object value) { return where(column, "<>", value); }
    /** Adds an OR inequality predicate. */
    public ConditionBuilder orWhereNot(String column, Object value) { return orWhere(column, "<>", value); }
    /** Adds an IS NULL predicate. */
    public ConditionBuilder whereNull(String column) { return where(column, null); }
    /** Adds an IS NOT NULL predicate. */
    public ConditionBuilder whereNotNull(String column) { return whereNot(column, null); }
    /** Adds an OR Null predicate with the same validation as its AND variant. */
    public ConditionBuilder orWhereNull(String column) { return orWhere(column, null); }
    /** Adds an OR NotNull predicate with the same validation as its AND variant. */
    public ConditionBuilder orWhereNotNull(String column) { return orWhereNot(column, null); }
    /** Adds a bound LIKE pattern predicate. */
    public ConditionBuilder whereLike(String column, String value) { return where(column, "LIKE", value); }
    /** Adds a bound NOT LIKE pattern predicate. */
    public ConditionBuilder whereNotLike(String column, String value) { return where(column, "NOT LIKE", value); }
    /** Adds an OR Like predicate with the same validation as its AND variant. */
    public ConditionBuilder orWhereLike(String column, String value) { return orWhere(column, "LIKE", value); }
    /** Adds an OR NotLike predicate with the same validation as its AND variant. */
    public ConditionBuilder orWhereNotLike(String column, String value) { return orWhere(column, "NOT LIKE", value); }
    private ConditionBuilder in(boolean or, boolean not, String column, Collection<?> values) {
        String name = dialect.name(column);
        if (values.isEmpty()) return add(or, not ? "1 = 1" : "1 = 0", List.of(), !not);
        return add(or, name + (not ? " NOT IN (" : " IN (") + String.join(", ", Collections.nCopies(values.size(), "?")) + ")",
                new ArrayList<>(values), true);
    }
    /** Adds an IN predicate; an empty collection matches no rows. */
    public ConditionBuilder whereIn(String column, Collection<?> values) { return in(false, false, column, values); }
    /** Adds a NOT IN predicate; an empty collection matches all rows. */
    public ConditionBuilder whereNotIn(String column, Collection<?> values) { return in(false, true, column, values); }
    /** Adds an OR In predicate with the same validation as its AND variant. */
    public ConditionBuilder orWhereIn(String column, Collection<?> values) { return in(true, false, column, values); }
    /** Adds an OR NotIn predicate with the same validation as its AND variant. */
    public ConditionBuilder orWhereNotIn(String column, Collection<?> values) { return in(true, true, column, values); }
    private ConditionBuilder between(boolean or, boolean not, String column, Object low, Object high) {
        return add(or, dialect.name(column) + (not ? " NOT BETWEEN ? AND ?" : " BETWEEN ? AND ?"), Arrays.asList(low, high), true);
    }
    /** Adds an inclusive bound range predicate. */
    public ConditionBuilder whereBetween(String column, Object low, Object high) { return between(false, false, column, low, high); }
    /** Adds an excluded inclusive range predicate. */
    public ConditionBuilder whereNotBetween(String column, Object low, Object high) { return between(false, true, column, low, high); }
    /** Adds an OR Between predicate with the same validation as its AND variant. */
    public ConditionBuilder orWhereBetween(String column, Object low, Object high) { return between(true, false, column, low, high); }
    /** Adds an OR NotBetween predicate with the same validation as its AND variant. */
    public ConditionBuilder orWhereNotBetween(String column, Object low, Object high) { return between(true, true, column, low, high); }
    private ConditionBuilder group(boolean or, UnaryOperator<ConditionBuilder> callback) {
        var result = Objects.requireNonNull(callback.apply(new ConditionBuilder(dialect)));
        return add(or, result.sql.isEmpty() ? "" : "(" + result.sql + ")", result.bindings, result.restricted);
    }
    /** Adds a bound comparison or nested predicate group. */
    public ConditionBuilder where(UnaryOperator<ConditionBuilder> callback) { return group(false, callback); }
    /** Adds an OR comparison or nested predicate group. */
    public ConditionBuilder orWhere(UnaryOperator<ConditionBuilder> callback) { return group(true, callback); }
    private ConditionBuilder column(boolean or, String left, String operator, String right) {
        String op = SqlDialect.operator(operator);
        return add(or, dialect.name(left) + " " + op + " " + dialect.name(right), List.of(), false);
    }
    /** Compares validated column identifiers without binding them as values. */
    public ConditionBuilder whereColumn(String left, String right) { return column(false, left, "=", right); }
    /** Compares validated column identifiers without binding them as values. */
    public ConditionBuilder whereColumn(String left, String operator, String right) { return column(false, left, operator, right); }
    /** Adds an OR Column predicate with the same validation as its AND variant. */
    public ConditionBuilder orWhereColumn(String left, String operator, String right) { return column(true, left, operator, right); }
    private ConditionBuilder exists(boolean or, boolean not, QueryBuilder query) {
        var compiled = query.compile();
        return add(or, (not ? "NOT EXISTS (" : "EXISTS (") + compiled.sql() + ")", compiled.bindings(), false);
    }
    /** Adds a correlated or uncorrelated EXISTS subquery. */
    public ConditionBuilder whereExists(QueryBuilder query) { return exists(false, false, query); }
    /** Adds a NOT EXISTS subquery. */
    public ConditionBuilder whereNotExists(QueryBuilder query) { return exists(false, true, query); }
    /** Adds an OR Exists predicate with the same validation as its AND variant. */
    public ConditionBuilder orWhereExists(QueryBuilder query) { return exists(true, false, query); }
    /** Adds an OR NotExists predicate with the same validation as its AND variant. */
    public ConditionBuilder orWhereNotExists(QueryBuilder query) { return exists(true, true, query); }
    /** Adds developer-controlled SQL with ordered bound values. */
    public ConditionBuilder whereRaw(String sql, Object... values) { return add(false, sql, Arrays.asList(values), false); }
    /** Adds an OR Raw predicate with the same validation as its AND variant. */
    public ConditionBuilder orWhereRaw(String sql, Object... values) { return add(true, sql, Arrays.asList(values), false); }
}
