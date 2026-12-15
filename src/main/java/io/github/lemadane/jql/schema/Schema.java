package io.github.lemadane.jql.schema;

import io.github.lemadane.jql.Jql;
import java.util.*;
import java.util.function.Consumer;

/** Small portable schema builder. No implicit migrations or destructive emulation. */
public final class Schema {
    private final Jql db;
    /** Creates Schema with the supplied configuration or immutable values. */
    public Schema(Jql db) { this.db = db; }
    /** Creates a table from the supplied definition. */
    public void createTable(String name, Consumer<TableBuilder> definition) { create(name, definition, false); }
    /** Creates the table only when it is absent. */
    public void createTableIfNotExists(String name, Consumer<TableBuilder> definition) { create(name, definition, true); }
    private void create(String name, Consumer<TableBuilder> definition, boolean ifNotExists) {
        String table = db.dialect().name(name);
        var builder = new TableBuilder(db.dialect()); definition.accept(builder);
        db.execute("CREATE TABLE " + (ifNotExists ? "IF NOT EXISTS " : "") + table + " (" + builder.sql() + ")");
    }
    /** Drops the named table. */
    public void dropTable(String name) { db.execute("DROP TABLE " + db.dialect().name(name)); }
    /** Drops the table only when it exists. */
    public void dropTableIfExists(String name) { db.execute("DROP TABLE IF EXISTS " + db.dialect().name(name)); }
    /** Renames a table without rebuilding it. */
    public void renameTable(String from, String to) {
        db.execute("ALTER TABLE " + db.dialect().name(from) + " RENAME TO " + db.dialect().name(to));
    }
    /** Creates an index over explicitly selected columns. */
    public void index(String table, String name, boolean unique, String... columns) {
        if (columns.length == 0) throw new IllegalArgumentException("Index needs columns");
        db.execute("CREATE " + (unique ? "UNIQUE " : "") + "INDEX " + db.dialect().name(name) + " ON "
                + db.dialect().name(table) + " (" + String.join(", ", Arrays.stream(columns).map(db.dialect()::name).toList()) + ")");
    }
    /** Checks exact table names; metadata wildcard characters are never interpreted as matches. */
    public boolean hasTable(String name) {
        db.dialect().name(name);
        if (name.contains(".")) throw new IllegalArgumentException("Metadata lookup currently requires unqualified table names");
        return db.withConnection(connection -> {
            try (var tables = connection.getMetaData().getTables(connection.getCatalog(), db.dialect() == io.github.lemadane.jql.dialect.SqlDialect.ORACLE ? connection.getSchema() : null, "%", new String[]{"TABLE"})) {
                while (tables.next()) if (name.equals(tables.getString("TABLE_NAME"))) return true;
                return false;
            }
        });
    }
    /** Checks an exact, unqualified table and column name using JDBC metadata. */
    public boolean hasColumn(String table, String column) {
        db.dialect().name(table); db.dialect().name(column);
        if (table.contains(".") || column.contains(".")) throw new IllegalArgumentException("Metadata lookup requires unqualified names");
        return db.withConnection(connection -> {
            try (var columns = connection.getMetaData().getColumns(connection.getCatalog(), db.dialect() == io.github.lemadane.jql.dialect.SqlDialect.ORACLE ? connection.getSchema() : null, "%", "%")) {
                while (columns.next()) {
                    if (table.equals(columns.getString("TABLE_NAME")) && column.equals(columns.getString("COLUMN_NAME"))) return true;
                }
                return false;
            }
        });
    }
}
