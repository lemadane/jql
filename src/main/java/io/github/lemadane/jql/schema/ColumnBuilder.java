package io.github.lemadane.jql.schema;

import io.github.lemadane.jql.dialect.SqlDialect;
import java.math.BigDecimal;
import java.util.*;

/** A column definition, mutable only during its table-definition callback. */
public final class ColumnBuilder {
    private final SqlDialect dialect;
    private final String name;
    private final String type;
    private final List<String> modifiers = new ArrayList<>();
    ColumnBuilder(SqlDialect dialect, String name, String type) { this.dialect = dialect; this.name = dialect.name(name); this.type = type; }
    /** Adds a primary-key constraint. */
    public ColumnBuilder primary() { modifiers.add("PRIMARY KEY"); return this; }
    /** Adds a unique constraint. */
    public ColumnBuilder unique() { modifiers.add("UNIQUE"); return this; }
    /** Permits SQL NULL values. */
    public ColumnBuilder nullable() { modifiers.add("NULL"); return this; }
    /** Rejects SQL NULL values. */
    public ColumnBuilder notNull() { modifiers.add("NOT NULL"); return this; }
    /** DDL defaults are escaped literals because JDBC parameters are not supported in DDL. */
    public ColumnBuilder defaultValue(Object value) {
        String literal;
        if (value == null) literal = "NULL";
        else if (value instanceof Boolean b) literal = b ? "TRUE" : "FALSE";
        else if (value instanceof Number n) literal = new BigDecimal(n.toString()).toPlainString();
        else if (value instanceof String || value instanceof UUID || value instanceof java.time.temporal.TemporalAccessor)
            literal = "'" + value.toString().replace("'", "''") + "'";
        else throw new IllegalArgumentException("Unsupported default type");
        modifiers.add("DEFAULT " + literal);
        return this;
    }
    /** References a validated column and table. */
    public ColumnBuilder references(String column, String table) {
        modifiers.add("REFERENCES " + dialect.name(table) + " (" + dialect.name(column) + ")"); return this;
    }
    private String action(String action) {
        String result = action.toUpperCase(Locale.ROOT);
        if (!Set.of("CASCADE", "RESTRICT", "NO ACTION", "SET NULL", "SET DEFAULT").contains(result))
            throw new IllegalArgumentException("Invalid referential action");
        return result;
    }
    /** Configures an allowlisted foreign-key delete action. */
    public ColumnBuilder onDelete(String action) { modifiers.add("ON DELETE " + action(action)); return this; }
    /** Configures an allowlisted foreign-key update action. */
    public ColumnBuilder onUpdate(String action) { modifiers.add("ON UPDATE " + action(action)); return this; }
    String sql() { return name + " " + type + (modifiers.isEmpty() ? "" : " " + String.join(" ", modifiers)); }
}
