# Changelog

## 0.1.0 — 2026-12-16

Initial implementation of immutable queries, prepared CRUD, records and POJOs, bounded virtual-thread execution, transactional savepoints, schema creation, transactional migrations, pagination, streaming, optional Spring integration, benchmarks and build artifacts.

Released on GitHub and GitHub Packages. Also published to Maven Central; public artifact checksums verified. See PROGRESS.md for verification evidence and incomplete requirements.

SQL execution now always uses virtual threads. `CALLER_THREAD` was replaced by `VIRTUAL_THREAD_BOUND`; integrations preserve transactions already on virtual threads. The Spring adapter rejects platform-thread transactions before executing SQL, and the Boot REST sample enables virtual request threads.

Added Oracle Database 26ai dialect detection, generated keys, pagination, table aliases, MERGE upsert, duplicate-tolerant inserts, savepoint handling and an opt-in Oracle integration contract. See docs/oracle-local.md for the supported scope and limitations.

## 0.1.0 — AI integration

- Added AgentQueryGateway for policy-constrained structured reads, approved-schema discovery, SQL preview, row caps, mandatory filters and sanitized audit events.
- Added agent development guidance, a tool request JSON Schema, integration documentation and security regression tests.
- Corrected current GitHub/CI status and Oracle dialect documentation.

## 0.1.0 — MCP service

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

- Resumed release verification and corrected stale release/CI status in README.md and PROGRESS.md; recorded the unsigned Central bundle blocker.
- Verified live JitPack downloads and Spring dependency mapping; recorded authorized Central publication pending local GPG unlock.
- Signed and validated both Maven Central modules, uploaded the bundle, and requested publication; public availability remains pending Central processing.
- Added prominent README links and installation examples for Maven Central, GitHub Packages and JitPack; verified Central publication and all 20 public payload/signature downloads.
