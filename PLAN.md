# Jql implementation plan

Each phase requires executable tests, compilation, review, and updated progress before acceptance.

1. Foundation: Java 21 Gradle wrapper, no runtime dependencies, owned JDBC scopes, bounded virtual execution, dialect compilation.
2. Queries: immutable SELECT and predicates, safe parameter binding, CRUD, guarded modifications, terminal methods.
3. Mapping: records, POJOs, scalars, custom mappers, cached metadata, explicit conversion failures.
4. Advanced operations: thread-confined transactions/savepoints, joins, aggregates, subqueries, keys, batches, pagination, streaming.
5. Compatibility: real PostgreSQL/MySQL/SQLite tests, capabilities and dialect-specific inserts/types.
6. Schema/migrations: schema DSL, constraints, migration ordering/checksums/locking/recovery.
7. Enterprise: optional Spring integration, listeners, cancellation/concurrency verification, independent JMH workloads.
8. Release: complete guides/examples/JavaDoc, CI 21/25, coverage >=90%, signed publication preparation, security/API review.

The complete supplied specification remains the acceptance contract. Partial phases are not complete. No remote publishing or release is authorized.

## Checkpoint and next acceptance tests

The first implementation pass spans all eight phases but does not satisfy every requirement. PROGRESS.md provides the per-phase acceptance review. ENGINEERING_REPORT.md records measured verification results. Resume from these files rather than rebuilding the scaffold.

Highest-priority acceptance cases for the next pass:

- Disposable MySQL service: generated numeric and textual UUID keys, binding types, upsert semantics, rollback and schema behavior.
- PostgreSQL/MySQL large results: driver fetch modes that demonstrate bounded memory, early close, consumer failures and cancellation inside explicitly owned read scopes.
- Failed transaction commit/rollback/savepoint/state restoration with pool proxies: original causes retained, unusable connections aborted, no accidental commit on restoration.
- Schema alteration and MySQL migration crash recovery: no destructive implicit rebuilds and actionable recovery state.
- Setter-only JavaBeans and fluent IN/FROM subqueries: executable API examples and consistent mapping errors.
- Full JMH campaign: forked warmups, comparable pooled connection limits, allocation/percentiles/shared-server contention, reproducible environment metadata.

No phase should be relabeled fully complete until its remaining acceptance cases and documentation are finished.
