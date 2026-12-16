# Implementation progress

Status: **tested, resumable implementation; the complete requested specification is not finished**. No public artifacts or releases were found in the latest registry verification. The GitHub remote is configured and the initial commit is pushed; the initial hosted Verify workflow failed. The original acceptance contract is preserved in docs/REQUIREMENTS.txt.

## Virtual-thread requirement update

The latest user requirement supersedes the original caller-thread option in docs/REQUIREMENTS.txt. All SQL execution policies now use virtual threads. Spring transactions must begin on virtual threads; platform-thread transactions are rejected before Jql executes SQL. `CALLER_THREAD` is replaced by `VIRTUAL_THREAD_BOUND`. Regression checks cover JDBC acquisition/execution across CRUD, batches, schema, migrations, nested transactions and streams, plus Spring commit/rollback and platform-transaction rejection.

## Phase acceptance review

| Phase | Implemented and exercised | Outstanding acceptance work |
| --- | --- | --- |
| 1 Foundation | Gradle 9.2.1 wrapper, checksum, Java 21 toolchain, MIT, JDBC ownership, bounded virtual scopes, dialect interface, SQLite | Broader pool/driver failure injection |
| 2 Core queries | Immutable SELECT/WHERE/order/limits, prepared CRUD, fluent/map/object writes, mass-write guards, terminal methods | Final API consistency review and dedicated compiler separation |
| 3 Mapping | ClassValue-cached records/field POJOs, strict scalar conversions, aliases, custom row mappers | Setter-only JavaBeans, large-object materialization, broader server temporal/UUID variants |
| 4 Advanced | Transactions/savepoints, joins/CTEs/EXISTS/unions, batches, generated keys, aggregates, offset/simple/keyset pages, chunks, bounded streams | General IN/FROM/SELECT subquery DSL, composite/reverse cursors, transaction/thread-bound streams, driver fetch modes, advanced non-inner join lambdas |
| 5 Compatibility | Real SQLite and PostgreSQL CRUD/keys/transactions; MySQL smoke contract passed on MariaDB 10.11.14; actual MySQL 8.4.13 integration contract passed | broader cross-database schema/temporal/cancellation matrix |
| 6 Schema/migrations | Create/drop/rename/metadata/indexes, column DSL, primary/unique/reference constraints, lock/checksum/history/rollback migrations | alterTable, arbitrary autoIncrement modifier, composite foreign keys/custom types, MySQL partial-DDL recovery, stronger first-run initialization-race handling |
| 7 Enterprise | Spring transaction adapter and Boot 3.5/4 tests; cancellation, cleanup and concurrency tests; eager-query listener; JMH module | Complete stream/batch/key listener events, fault injection around failed rollback/commit/state restoration, shared-server/pool benchmark campaigns |
| 8 Release | Guides, runnable examples, JavaDoc/source/main JARs and POMs, unsigned Central bundle, CI, coverage gate | JavaDoc tag/warning cleanup, maintainer API/security audit, signed Central validation and namespace ownership, successful hosted CI and JitPack verification |

## Design and behavioral limits

- Queries combine conditions left-to-right with explicit parentheses. Group explicitly for alternate precedence.
- Query/binding collections are immutable, but application-supplied mutable JDBC values are not deep-copied.
- SQL NULL scalar aggregates are Optional.empty(); nullable scalar lists/pages retain null entries.
- A primary-key cursor requires a unique, non-null ascending key and a projection containing that key.
- Root callback reentry is rejected; use the transaction handle. Transaction handles cannot cross threads or outlive their callback.
- Lazy streaming buffers at most 32 mapped rows in Jql, but network drivers may buffer more. PostgreSQL/MySQL server-cursor fetch modes are not configured yet.
- SQLite foreign-key PRAGMAs and driver/session settings remain application/DataSource responsibilities.
- Cancellation is best effort. Jql waits for worker cleanup even if a driver ignores cancellation; latency is not bounded by Jql independently of the driver.
- Migration checksums are supplied source SHA-256 values; the registry does not compute them from bytecode. Keep the returned manager to retain registrations.
- Core observers currently cover eager SELECT and ordinary updates, not every batch/generated-key/stream path.
- Default virtual dispatch blocks the platform caller and does not imply higher throughput.

## Historical verification environment

Initial workspace was empty. A local Git repository was initialized without committing or pushing. Installed JDKs: Corretto 21.0.9 and 25.0.2. Real temporary SQLite files use sqlite-jdbc 3.49.1.0. A private PostgreSQL 16 cluster was created under ignored build/postgres-data on loopback port 55439, separate from the existing system server. It is stopped after verification.

Docker is unavailable; rootless Podman is now installed. At the user's request, the existing MySQL integration smoke test was run successfully against an isolated MariaDB 10.11.14 instance on loopback port 53316, using MySQL Connector/J 9.3.0 and Java 21. The server and temporary database files were removed afterward; the system MariaDB instance was untouched. This verifies the tested MariaDB compatibility paths, not actual MySQL behavior. At that checkpoint, CI defined an actual MySQL 8.4 service but hosted CI had not run. The subsequent initial GitHub Verify run failed.

Final measured results and commands are recorded in ENGINEERING_REPORT.md. JaCoCo includes all core production classes without exclusions and enforces 90% line coverage. Core runtime dependency verification uses both jdeps and the generated POM.

## Resume sequence

1. Extend cross-database cases for UUIDs, temporal values, schema constraints and failure behavior.
2. Implement driver-aware fetch configuration and decide the explicit transaction/thread-bound streaming contract before broadening stream support.
3. Add schema alteration and complete migration recovery for nontransactional DDL; retain the conservative unsupported-operation failures until tested.
4. Complete JavaBeans and missing fluent subquery/join variants, then extract SQL compilation from the public builder and narrow advanced helper exposure.
5. Add transaction/pool fault injection and complete telemetry paths. Run independent, comparable JMH campaigns; do not promote smoke numbers as results.
6. Perform the API/security review, verify signed staging and external namespace ownership, then request authorization only for actual publication or remote release actions.

## Oracle installation and compatibility probe

Oracle AI Database 26ai Free 23.26.4.0.0 was installed from Oracle's official container registry with rootless Podman. JDBC connection and `SELECT 1 FROM DUAL` passed. The initial Jql connection failed with `Unsupported database: Oracle`. This is now resolved by the Oracle 26ai dialect and a real-server integration contract; Oracle migrations, default-only inserts and standalone TIME remain unsupported. See [local setup and verification](docs/oracle-local.md).

## Actual MySQL verification

MySQL Community Server 8.4.13 is installed in the persistent `jql-mysql84` container on loopback port 53306. Its integration test and the Oracle test passed together with the core check/coverage gate. MySQL verification is no longer pending. See [setup](docs/mysql-local.md) and ENGINEERING_REPORT.md for details.

## AI integration gateway

Added a dependency-free structured read gateway with approved-schema discovery, placeholder SQL preview, table/column policies, mandatory equality predicates, bounded row requests, and sanitized outcome audit events. Added AGENTS.md, an integration guide, and a JSON Schema for tool adapters. Policies remain application-owned. The subsequent optional MCP service supplies authenticated HTTP transport and provider-neutral evaluation tooling; see below. Verification is recorded in ENGINEERING_REPORT.md.


## MCP service and provider-neutral evaluation

Added the optional `jql-mcp` application using the official SDK's 2026-07-28 protocol.
It exposes discover/preview/select tools on loopback HTTP, authenticates provisioned
service credentials on every request, applies per-client policies, and enforces
request/response, concurrency and per-client rate limits. Includes private credential
setup, deployment templates and a ten-case evaluator for reference requests or externally
generated model predictions. Per user instruction, no paid model calls were made.
Build/test evidence is recorded in ENGINEERING_REPORT.md. Public deployment and OAuth
identity-provider integration are environment-specific operations, not performed here.
