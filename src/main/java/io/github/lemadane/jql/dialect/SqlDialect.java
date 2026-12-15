package io.github.lemadane.jql.dialect;

import java.util.List;

/** Extensible SQL rendering contract. Built-in implementations are stateless. */
public interface SqlDialect {
    /** Oracle Database 26ai SQL rendering. */
    SqlDialect ORACLE = BuiltinDialect.ORACLE;
    /** PostgreSQL quoting, pagination and conflict syntax. */
    SqlDialect POSTGRESQL = BuiltinDialect.POSTGRESQL;
    /** MySQL quoting, pagination and duplicate-key syntax. */
    SqlDialect MYSQL = BuiltinDialect.MYSQL;
    /** Portable SQLite syntax and conservative parameter limits. */
    SqlDialect SQLITE = BuiltinDialect.SQLITE;
    /** Detects a supported dialect from a JDBC product name. */
    static SqlDialect detect(String product) { return BuiltinDialect.detect(product); }
    /** Validates and normalizes an allowlisted comparison operator. */
    static String operator(String operator) { return BuiltinDialect.operator(operator); }
    /** Quotes qualified identifiers, wildcards and explicit AS aliases. */
    String identifier(String input);
    /** Renders a table reference and optional alias. */
    default String tableIdentifier(String input) { return identifier(input); }
    /** Quotes a qualified identifier without aliases or wildcards. */
    String name(String input);
    /** Renders validated numeric LIMIT/OFFSET clauses. */
    String pagination(Integer limit, Integer offset);
    /** Rejects join types that this dialect does not support. */
    void requireJoin(String kind);
    /** Returns the conservative maximum bound parameter count. */
    int parameterLimit();
    /** Returns the full type and constraints for an integral identity key. */
    String identityType();
    /** Reports whether INSERT RETURNING retrieves generated keys. */
    boolean returning();
    /** Renders an insert that uses database defaults for every column. */
    String defaultInsert(String table);
    /** Adds dialect-specific conflict-ignore syntax to a compiled insert. */
    String insertOrIgnore(String insert);
    /** Adds conflict-update syntax with validated column names. */
    String upsert(String insert, List<String> conflict, List<String> updates);
    /** Adapts enums and instants to standard JDBC representations; custom dialects may override. */
    default Object jdbcValue(Object value) {
        if (value instanceof Enum<?> enumeration) return enumeration.name();
        if (value instanceof java.time.Instant instant) return java.sql.Timestamp.from(instant);
        return value;
    }
    /** Maps a portable uuid, binary or json type to dialect SQL. */
    String type(String portable);
}
