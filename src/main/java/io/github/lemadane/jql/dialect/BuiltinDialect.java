package io.github.lemadane.jql.dialect;

import io.github.lemadane.jql.exception.UnsupportedDialectException;
import java.util.*;
import java.util.stream.Collectors;

/** Built-in SQL dialects. Identifier input is structural, never arbitrary SQL. */
enum BuiltinDialect implements SqlDialect {
    ORACLE('"', 65535), POSTGRESQL('"', 65535), MYSQL('`', 65535), SQLITE('"', 999);

    private final char quote;
    private final int parameterLimit;
    BuiltinDialect(char quote, int parameterLimit) {
        this.quote = quote;
        this.parameterLimit = parameterLimit;
    }
    /** Detects supported databases from JDBC product names. */
    public static SqlDialect detect(String product) {
        String name = product.toLowerCase(Locale.ROOT);
        if (name.contains("oracle")) return ORACLE;
        if (name.contains("postgresql")) return POSTGRESQL;
        if (name.contains("mysql")) return MYSQL;
        if (name.contains("sqlite")) return SQLITE;
        throw new UnsupportedDialectException("Unsupported database: " + product);
    }
    /** Quotes a qualified identifier, optionally including an AS alias. */
    public String identifier(String input) {
        Objects.requireNonNull(input, "identifier");
        String[] alias = input.trim().split("(?i)\\s+as\\s+", -1);
        if (alias.length > 2) throw new IllegalArgumentException("Invalid identifier: " + input);
        String result = qualified(alias[0], true);
        if (alias.length == 2) {
            if (alias[1].contains(".")) throw new IllegalArgumentException("Aliases must be unqualified identifiers");
            result += " AS " + qualified(alias[1], false);
        }
        return result;
    }
    @Override public String tableIdentifier(String input) {
        String sql = identifier(input);
        return this == ORACLE ? sql.replace(" AS ", " ") : sql;
    }
    /** Quotes an identifier without allowing aliases or wildcards. */
    public String name(String input) { return qualified(input, false); }
    private String qualified(String input, boolean star) {
        String[] parts = input.split("\\.", -1);
        var quoted = new ArrayList<String>();
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (star && part.equals("*") && i == parts.length - 1) quoted.add("*");
            else {
                if (!part.matches("[A-Za-z_][A-Za-z0-9_]*"))
                    throw new IllegalArgumentException("Invalid identifier: " + input);
                quoted.add(quote + part + quote);
            }
        }
        return String.join(".", quoted);
    }
    /** Validates a comparison operator. */
    public static String operator(String input) {
        String op = input.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("=", "!=", "<>", "<", "<=", ">", ">=", "LIKE", "NOT LIKE").contains(op))
            throw new IllegalArgumentException("Unsupported operator: " + input);
        return op;
    }
    /** Renders pagination; MySQL and SQLite need a limit with an offset. */
    public String pagination(Integer limit, Integer offset) {
        if (this == ORACLE) return (offset == null ? "" : " OFFSET " + offset + " ROWS")
                + (limit == null ? "" : " FETCH NEXT " + limit + " ROWS ONLY");
        String sql = limit == null ? "" : " LIMIT " + limit;
        if (offset != null) {
            if (limit == null && this != POSTGRESQL)
                sql += this == MYSQL ? " LIMIT 18446744073709551615" : " LIMIT -1";
            sql += " OFFSET " + offset;
        }
        return sql;
    }
    /** Rejects unsupported join types before execution. */
    public void requireJoin(String kind) {
        if ((kind.equals("FULL") && this != POSTGRESQL && this != ORACLE) || (kind.equals("RIGHT") && this == SQLITE))
            throw new UnsupportedDialectException(kind + " JOIN is not enabled for " + this);
    }
    /** Renders dialect-specific conflict-ignore syntax. */
    @Override public String insertOrIgnore(String insert) {
        if (this == ORACLE) return "BEGIN " + insert + "; EXCEPTION WHEN DUP_VAL_ON_INDEX THEN NULL; END;";
        return this == MYSQL ? insert.replaceFirst("INSERT INTO", "INSERT IGNORE INTO") : insert + " ON CONFLICT DO NOTHING";
    }
    /** Renders dialect-specific conflict-update syntax. */
    @Override public String upsert(String insert, List<String> conflict, List<String> updates) {
        if (conflict.isEmpty() || updates.isEmpty()) throw new IllegalArgumentException("Upsert requires conflict and update columns");
        if (this == ORACLE) return oracleMerge(insert, conflict, updates);
        String columns = conflict.stream().map(this::name).collect(Collectors.joining(", "));
        String assignments = updates.stream().map(column -> name(column) + " = " +
                (this == MYSQL ? "VALUES(" + name(column) + ")" : "excluded." + name(column))).collect(Collectors.joining(", "));
        return insert + (this == MYSQL ? " ON DUPLICATE KEY UPDATE " : " ON CONFLICT (" + columns + ") DO UPDATE SET ") + assignments;
    }
    private String oracleMerge(String insert, List<String> conflict, List<String> updates) {
        int start = insert.indexOf(" (");
        int end = insert.indexOf(") VALUES (");
        if (!insert.startsWith("INSERT INTO ") || start < 0 || end < 0)
            throw new IllegalArgumentException("Oracle upsert requires an explicit-column insert");
        String table = insert.substring(12, start);
        var columns = Arrays.asList(insert.substring(start + 2, end).split(", "));
        for (String key : conflict) if (!columns.contains(name(key)))
            throw new IllegalArgumentException("Conflict column is absent: " + key);
        for (String column : updates) if (conflict.contains(column))
            throw new IllegalArgumentException("Oracle MERGE cannot update a conflict column");
        String source = columns.stream().map(c -> "? " + c).collect(Collectors.joining(", "));
        String on = conflict.stream().map(c -> "t." + name(c) + " = s." + name(c)).collect(Collectors.joining(" AND "));
        String set = updates.stream().map(c -> "t." + name(c) + " = s." + name(c)).collect(Collectors.joining(", "));
        return "MERGE INTO " + table + " t USING (SELECT " + source + " FROM DUAL) s ON (" + on
                + ") WHEN MATCHED THEN UPDATE SET " + set + " WHEN NOT MATCHED THEN INSERT ("
                + String.join(", ", columns) + ") VALUES ("
                + columns.stream().map(c -> "s." + c).collect(Collectors.joining(", ")) + ")";
    }
    /** Converts dialect-specific UUID and temporal representations before JDBC binding. */
    @Override public Object jdbcValue(Object value) {
        if (value instanceof UUID && this != POSTGRESQL) return value.toString();
        if (value instanceof java.time.temporal.TemporalAccessor && this == SQLITE) return value.toString();
        return SqlDialect.super.jdbcValue(value);
    }
    /** Maps a portable type to dialect SQL. */
    @Override public String type(String portable) {
        return switch (portable) {
            case "uuid" -> this == POSTGRESQL ? "UUID" : "VARCHAR(36)";
            case "binary" -> this == POSTGRESQL ? "BYTEA" : "BLOB";
            case "json" -> this == SQLITE ? "TEXT" : "JSON";
            default -> throw new IllegalArgumentException("Unknown portable type: " + portable);
        };
    }
    /** Conservative number of parameters per statement. */
    public int parameterLimit() { return parameterLimit; }
    /** SQL type for an automatically generated integral primary key. */
    public String identityType() {
        return switch (this) {
            case ORACLE -> "NUMBER(19) GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY";
            case SQLITE -> "INTEGER PRIMARY KEY AUTOINCREMENT";
            case MYSQL -> "BIGINT PRIMARY KEY AUTO_INCREMENT";
            case POSTGRESQL -> "BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY";
        };
    }
    /** Whether INSERT RETURNING is used for generated keys. */
    public boolean returning() { return this != MYSQL && this != ORACLE; }
    /** Renders a default-values insert. */
    public String defaultInsert(String table) {
        if (this == ORACLE) throw new UnsupportedDialectException("Oracle default insert requires an explicit column with DEFAULT");
        return "INSERT INTO " + name(table) + (this == MYSQL ? " () VALUES ()" : " DEFAULT VALUES");
    }
}
