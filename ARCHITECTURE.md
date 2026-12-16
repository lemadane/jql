# Architecture

## Resource ownership and execution

Jql is a thread-safe facade over a connection factory, immutable configuration and one ExecutionEngine. An external DataSource is never closed unless passed through connectOwned. DriverManager connections are owned individually, not pooled. The core artifact depends only on JDK java.base and java.sql, confirmed with jdeps and the generated Maven POM.

ExecutionEngine uses one managed virtual-thread-per-task executor and a fair semaphore. Existing virtual threads run inline. Platform callers wait synchronously; thread-bound integrations retain existing virtual-thread transactions and reject platform-thread transactions. JDBC acquisition, statements, eager mapping and cleanup remain in one scope. Nested root connection scopes are rejected; transaction handles reuse their one connection and owning thread.

Interrupting a dispatched call attempts Statement.cancel and interrupts its worker. The caller waits for cleanup rather than using Future.cancel, whose completed state alone would not establish that JDBC has stopped using its connection. Driver behavior still governs cancellation latency.

## Query representation and dialects

QueryBuilder privately copies its state on each fluent call; shared lists, conditions and compiled bindings are immutable. ConditionBuilder composes SQL fragments with explicit parentheses and preserves binding order. Its conservative write-guard metadata does not treat raw SQL, EXISTS, column comparisons or constant-true predicates as authorization for unrestricted modifications.

CompiledQuery separates generated SQL and ordered values. SqlDialect is an extensible contract; built-in stateless dialects own quoting, token validation, pagination, identity/default inserts, conflict syntax and value adaptation. SQL assembly currently lives primarily in QueryBuilder and ConditionBuilder. Extracting a dedicated compiler/AST and narrowing advanced public JDBC helpers remain API-design work, not hidden behind unfinished placeholder classes.

## Mapping and transactions

ClassValue holds reflection metadata without global strong classloader references. Records use canonical constructors; POJOs use a no-argument constructor and fields. TypeConverter rejects missing record components, null primitives, ambiguous labels, integral overflow/fractions and unsupported conversions. Detached Row objects expose typed accessors. Setter-only bean properties and driver-owned large objects need further work.

Transactions create child Jql handles with one connection and owning thread. Child handles are invalidated on exit; nested callbacks use savepoints. A failed savepoint recovery marks the outer transaction rollback-only. Root transactions restore auto-commit, isolation and read-only state. Failed rollback skips unsafe auto-commit restoration and attempts abort; commit outcomes are never retried automatically.

## Streaming and migrations

JdbcStream is a managed virtual producer with a 32-row queue. One worker owns all JDBC resources. Consumers get detached mapped rows. Close cancels and joins the producer, including producers queued behind the concurrency limit. Jql closes registered streams before executor shutdown. Streams do not escape transaction handles or thread-bound integration scopes. Driver-level cursor/fetch configuration remains outstanding.

MigrationManager snapshots an explicit ordered registry, validates supplied source checksums against history, and serializes batches with a database lock-row UPDATE. SQLite/PostgreSQL DDL and history updates share a transaction. MySQL migrations fail explicitly until nontransactional recovery is implemented. Nothing runs automatically during Jql initialization.

## Optional modules

- jql-spring: TransactionAwareDataSourceProxy plus virtual-thread-bound policy, Boot auto-configuration and integration tests.
- benchmarks: independent JMH dependencies and workloads, with a custom virtual-thread JMH executor.
- examples: shared SQLite/PostgreSQL/MySQL transactional CRUD executable.
- examples-spring: runnable Spring REST application.

See PROGRESS.md for verified behavior and gaps relative to docs/REQUIREMENTS.txt. Compilation and passing coverage gates do not by themselves certify completion of the full specification.


The optional `jql-mcp` application sits above AgentQueryGateway. Jetty admission and
credential checks attach a server-owned principal to the SDK transport context; the
MCP tool repository resolves that principal's immutable gateway policy on every call.
The service does not expose Jql/JDBC or raw SQL to clients. MCP/HTTP/JSON dependencies
remain outside the core artifact. The reference evaluation starts the packaged service
against an isolated SQLite fixture and records results without calling a model provider.
