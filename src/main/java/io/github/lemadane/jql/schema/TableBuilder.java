package io.github.lemadane.jql.schema;

import io.github.lemadane.jql.dialect.SqlDialect;
import java.util.*;

/** Collects portable CREATE TABLE definitions. */
public final class TableBuilder {
    private final SqlDialect dialect;
    private final List<ColumnBuilder> columns = new ArrayList<>();
    private final List<String> constraints = new ArrayList<>();
    private final Set<String> names = new HashSet<>();
    TableBuilder(SqlDialect dialect) { this.dialect = dialect; }
    private ColumnBuilder column(String name, String type) {
        if (!names.add(name.toLowerCase(Locale.ROOT))) throw new IllegalArgumentException("Duplicate column: " + name);
        var column = new ColumnBuilder(dialect, name, type); columns.add(column); return column;
    }
    /** Adds an auto-generated integral primary key. */
    public ColumnBuilder id() { return id("id"); }
    /** Adds an auto-generated integral primary key. */
    public ColumnBuilder id(String name) { return column(name, dialect.identityType()); }
    /** Adds a UUID-compatible column. */
    public ColumnBuilder uuid(String name) { return column(name, dialect.type("uuid")); }
    /** Adds a variable-length string column. */
    public ColumnBuilder string(String name) { return string(name, 255); }
    /** Adds a variable-length string column. */
    public ColumnBuilder string(String name, int length) {
        if (length < 1) throw new IllegalArgumentException("Length must be positive");
        return column(name, "VARCHAR(" + length + ")");
    }
    /** Adds a text column. */
    public ColumnBuilder text(String name) { return column(name, dialect == SqlDialect.ORACLE ? "CLOB" : "TEXT"); }
    /** Adds an integer column. */
    public ColumnBuilder integer(String name) { return column(name, "INTEGER"); }
    /** Adds a bigint column. */
    public ColumnBuilder bigInteger(String name) { return column(name, dialect == SqlDialect.ORACLE ? "NUMBER(19)" : "BIGINT"); }
    /** Adds a fixed-precision decimal column. */
    public ColumnBuilder decimal(String name, int precision, int scale) {
        if (precision < 1 || scale < 0 || scale > precision) throw new IllegalArgumentException("Invalid decimal precision/scale");
        return column(name, "DECIMAL(" + precision + ", " + scale + ")");
    }
    /** Adds a boolean column. */
    public ColumnBuilder bool(String name) { return column(name, "BOOLEAN"); }
    /** Adds a date column. */
    public ColumnBuilder date(String name) { return column(name, "DATE"); }
    /** Adds a time column. */
    public ColumnBuilder time(String name) {
        if (dialect == SqlDialect.ORACLE) throw new io.github.lemadane.jql.exception.UnsupportedDialectException("Oracle has no standalone TIME type; use timestamp");
        return column(name, "TIME");
    }
    /** Adds a timestamp column. */
    public ColumnBuilder timestamp(String name) { return column(name, "TIMESTAMP"); }
    /** Adds a binary column using the dialect type. */
    public ColumnBuilder binary(String name) { return column(name, dialect.type("binary")); }
    /** Adds JSON-compatible storage using the dialect type. */
    public ColumnBuilder json(String name) { return column(name, dialect.type("json")); }
    /** Adds nullable created_at and updated_at timestamp columns. */
    public void timestamps() { timestamp("created_at"); timestamp("updated_at"); }
    private String names(String... names) {
        if (names.length == 0) throw new IllegalArgumentException("Constraint requires columns");
        return String.join(", ", Arrays.stream(names).map(dialect::name).toList());
    }
    /** Adds a primary-key constraint. */
    public void primary(String... names) { constraints.add("PRIMARY KEY (" + names(names) + ")"); }
    /** Adds a unique constraint. */
    public void unique(String... names) { constraints.add("UNIQUE (" + names(names) + ")"); }
    String sql() {
        if (columns.isEmpty()) throw new IllegalArgumentException("Table requires columns");
        var all = new ArrayList<>(columns.stream().map(ColumnBuilder::sql).toList()); all.addAll(constraints);
        return String.join(", ", all);
    }
}
