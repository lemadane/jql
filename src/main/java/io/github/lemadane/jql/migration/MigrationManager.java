package io.github.lemadane.jql.migration;

import io.github.lemadane.jql.Jql;
import io.github.lemadane.jql.dialect.SqlDialect;
import io.github.lemadane.jql.exception.*;
import java.util.*;

/** Explicit migration registry with transactional history and database-backed serialization. */
public final class MigrationManager {
    /** Registry/history entry suitable for status displays. */
    public record Status(String version, String checksum, boolean applied) {}
    private record Entry(String version, String checksum, Migration migration) {}
    private final Jql db;
    private final SortedMap<String, Entry> entries = new TreeMap<>();
    /** Creates MigrationManager with the supplied configuration or immutable values. */
    public MigrationManager(Jql db) { this.db = db; }
    /** Registers a migration. Supply a lowercase SHA-256 of its version-controlled source. */
    public synchronized MigrationManager register(String version, String checksum, Migration migration) {
        if (!version.matches("[0-9A-Za-z_-]{1,100}")) throw new IllegalArgumentException("Invalid migration version");
        if (!checksum.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Expected SHA-256 checksum");
        Objects.requireNonNull(migration);
        if (entries.containsKey(version)) throw new IllegalArgumentException("Duplicate migration version: " + version);
        entries.put(version, new Entry(version, checksum, migration));
        return this;
    }
    private synchronized List<Entry> snapshot() { return List.copyOf(entries.values()); }
    private void initialize() {
        if (db.dialect() != SqlDialect.SQLITE && db.dialect() != SqlDialect.POSTGRESQL)
            throw new UnsupportedDialectException("Migrations currently require transactional DDL (SQLite or PostgreSQL); recovery for nontransactional DDL on MySQL/Oracle is not yet implemented");
        db.schema().createTableIfNotExists("jql_migration_lock", table -> { table.integer("id").primary(); table.integer("token").notNull(); });
        db.table("jql_migration_lock").insertOrIgnore(Map.of("id", 1, "token", 0));
        db.schema().createTableIfNotExists("jql_migrations", table -> {
            table.string("version", 100).primary(); table.string("checksum", 64).notNull(); table.integer("batch").notNull();
        });
    }
    private List<Map<String, Object>> history(Jql tx, List<Entry> registry) {
        // UPDATE obtains a row lock in PostgreSQL and a write lock in SQLite for the full transaction.
        tx.table("jql_migration_lock").where("id", 1).update(Map.of("token", 0));
        var history = tx.table("jql_migrations").orderBy("version").get();
        var registered = new HashMap<String, Entry>();
        for (Entry entry : registry) registered.put(entry.version, entry);
        for (var applied : history) {
            String version = applied.get("version").toString();
            Entry entry = registered.get(version);
            if (entry == null) throw new JqlException("Applied migration is not registered: " + version);
            if (!entry.checksum.equals(applied.get("checksum"))) throw new JqlException("Migration checksum changed: " + version);
        }
        return history;
    }
    /** Applies pending migrations in lexical version order, atomically as one batch. */
    public void migrate() {
        var registry = snapshot(); initialize();
        db.transaction(tx -> {
            var history = history(tx, registry);
            var applied = new HashSet<String>();
            int batch = 0;
            for (var item : history) { applied.add(item.get("version").toString()); batch = Math.max(batch, ((Number) item.get("batch")).intValue()); }
            int nextBatch = Math.addExact(batch, 1);
            String last = history.isEmpty() ? "" : history.getLast().get("version").toString();
            for (Entry entry : registry) {
                if (applied.contains(entry.version)) continue;
                if (entry.version.compareTo(last) < 0) throw new JqlException("Out-of-order migration: " + entry.version);
                try {
                    entry.migration.up(tx.schema());
                    tx.table("jql_migrations").insert(Map.of("version", entry.version, "checksum", entry.checksum, "batch", nextBatch));
                } catch (RuntimeException e) {
                    throw new JqlException("Migration " + entry.version + " failed; batch rolled back. Correct the migration and retry.", e);
                }
            }
        });
    }
    /** Reverses the latest batch in reverse version order, atomically. */
    public void rollback() {
        var registry = snapshot(); initialize();
        db.transaction(tx -> {
            var history = history(tx, registry);
            int batch = history.stream().mapToInt(row -> ((Number) row.get("batch")).intValue()).max().orElse(0);
            var registered = new HashMap<String, Entry>();
            for (Entry entry : registry) registered.put(entry.version, entry);
            for (var row : history.reversed()) {
                if (((Number) row.get("batch")).intValue() != batch) continue;
                var entry = registered.get(row.get("version").toString());
                entry.migration.down(tx.schema());
                tx.table("jql_migrations").where("version", entry.version).delete();
            }
        });
    }
    /** Lists registered migrations after validating all applied checksums. Creates metadata tables if absent. */
    public List<Status> status() {
        var registry = snapshot(); initialize();
        return db.transactionResult(tx -> {
            var history = history(tx, registry);
            var applied = new HashSet<String>();
            for (var row : history) applied.add(row.get("version").toString());
            return registry.stream().map(entry -> new Status(entry.version, entry.checksum, applied.contains(entry.version))).toList();
        });
    }
}
