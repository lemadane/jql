# Schema and migrations

The schema DSL supports create/create-if-absent, drop/drop-if-present, rename, exact-name table/column metadata checks, and standalone indexes. Columns include identity, UUID, string, text, integer, bigint, decimal, boolean, date, time, timestamp, binary and JSON. `timestamps()` creates nullable created_at/updated_at columns without automatic clock defaults or update triggers.

Column modifiers include primary, unique, nullable, notNull, literal defaults, references, onDelete and onUpdate. Table-level primary/unique accept composite column lists. Defaults are escaped SQL literals because JDBC parameters are generally unavailable in DDL. Raw database expressions are not accepted as defaults.

SQLite foreign-key enforcement must be enabled in the application's DataSource/connection configuration. SQLite type affinity does not enforce varchar lengths or fixed precision like server databases. MySQL DDL is not generally transactional. This version does not implement alterTable, arbitrary autoIncrement modifiers, composite foreign keys, database-specific custom column definitions, or destructive schema emulation.

```java
var migrations = db.migrations()
        .register("001_create_users", sourceSha256, new CreateUsersTable());
migrations.migrate();
var statuses = migrations.status();
migrations.rollback();
```

Keep the manager returned by `migrations()`; each call creates a new registry. Version strings sort lexically, so use zero-padded versions. Supply a lowercase SHA-256 of the migration's version-controlled source; the manager validates format and compares it against persisted history, but does not infer a source checksum from loaded bytecode.

Migration initialization is explicit. migrate/status/rollback create `jql_migrations` and `jql_migration_lock` if absent. A singleton lock-row UPDATE serializes migrations across processes through database locks. SQLite and PostgreSQL apply a pending batch and history transactionally; failure rolls back the batch. rollback reverses the latest batch. Unknown applied versions, changed checksums and out-of-order registrations fail clearly.

MySQL migration execution is explicitly unsupported until nontransactional DDL recovery is implemented. Schema initialization races may surface database errors and can be retried before a batch begins. Migration callbacks must limit themselves to database schema work: filesystem/network side effects cannot be rolled back. Configure lock-wait/query timeouts appropriate to deployment.
