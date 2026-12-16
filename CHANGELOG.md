# Changelog

## 0.1.0 — Unreleased

Initial implementation of immutable queries, prepared CRUD, records and POJOs, bounded virtual-thread execution, transactional savepoints, schema creation, transactional migrations, pagination, streaming, optional Spring integration, benchmarks and build artifacts.

Not published. See PROGRESS.md for verification evidence and incomplete requirements.

SQL execution now always uses virtual threads. `CALLER_THREAD` was replaced by `VIRTUAL_THREAD_BOUND`; integrations preserve transactions already on virtual threads. The Spring adapter rejects platform-thread transactions before executing SQL, and the Boot REST sample enables virtual request threads.

Added Oracle Database 26ai dialect detection, generated keys, pagination, table aliases, MERGE upsert, duplicate-tolerant inserts, savepoint handling and an opt-in Oracle integration contract. See docs/oracle-local.md for the supported scope and limitations.

## Unreleased — AI integration

- Added AgentQueryGateway for policy-constrained structured reads, approved-schema discovery, SQL preview, row caps, mandatory filters and sanitized audit events.
- Added agent development guidance, a tool request JSON Schema, integration documentation and security regression tests.
- Corrected current GitHub/CI status and Oracle dialect documentation.

## Unreleased — MCP service

- Added optional `jql-mcp` HTTP application with authenticated per-client policies,
  bounded payloads, rate/concurrency admission and sanitized request auditing.
- Added official MCP client integration tests, deployment templates, private credential
  setup and provider-neutral reference/model-prediction evaluation tooling.
- Added the reference evaluation to CI; no paid model calls are made.

## Release publishing

- Added a tag-driven GitHub Packages workflow for core and Spring, with downloaded
  artifact checksum verification and MCP release distributions.
- Added local GPG signing support and Central bundle validation/upload/status/publish
  tooling using existing user credentials without exposing secrets.
