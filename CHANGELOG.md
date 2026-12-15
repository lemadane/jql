# Changelog

## 0.1.0 — Unreleased

Initial implementation of immutable queries, prepared CRUD, records and POJOs, bounded virtual-thread execution, transactional savepoints, schema creation, transactional migrations, pagination, streaming, optional Spring integration, benchmarks and build artifacts.

Not published. See PROGRESS.md for verification evidence and incomplete requirements.

SQL execution now always uses virtual threads. `CALLER_THREAD` was replaced by `VIRTUAL_THREAD_BOUND`; integrations preserve transactions already on virtual threads. The Spring adapter rejects platform-thread transactions before executing SQL, and the Boot REST sample enables virtual request threads.

Added Oracle Database 26ai dialect detection, generated keys, pagination, table aliases, MERGE upsert, duplicate-tolerant inserts, savepoint handling and an opt-in Oracle integration contract. See docs/oracle-local.md for the supported scope and limitations.
