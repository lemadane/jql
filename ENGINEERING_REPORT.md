# Jql engineering report — 0.1.0 implementation checkpoint

The repository now contains a working, tested Java library and release artifact tooling. **The full supplied specification is not complete.** This is a resumable checkpoint, not a production-release certification. The precise phase-by-phase gap list is in [PROGRESS.md](PROGRESS.md); the original contract is in [docs/REQUIREMENTS.txt](docs/REQUIREMENTS.txt).

## Implemented features and structure

- Core (`src/main/java/io/github/lemadane/jql`): immutable fluent queries, validated SQL structure, prepared CRUD, generated keys, batching/upsert, joins/CTEs/EXISTS/unions, scalar terminals, record/field-POJO/custom mapping, pagination/chunks, bounded lazy streaming, schema creation and transactional migrations.
- Execution/transactions: managed virtual-thread-per-task executor, existing virtual-thread reuse, caller-thread policy, bounded database scopes, resource cleanup, interruption/cancellation, JDBC timeouts, thread-confined transactions and nested savepoints.
- `jql-spring`: Spring transaction-aware connections, Boot auto-configuration and batch participation in existing transactions.
- `benchmarks`: JMH query execution, compilation, record/POJO mapping and batch workloads, plus an existing-virtual-thread JMH executor.
- `examples` and `examples-spring`: runnable multi-database transactional CRUD and Spring REST examples.
- Gradle wrapper, MIT license, guides, architecture/progress records, CI matrices, source/JavaDoc JARs, POMs and local publication staging.

The core artifact's generated POM has **zero dependency entries**. `jdeps --print-module-deps` reports only `java.base,java.sql`. Applications supply their JDBC driver.

## Public API example

```java
record User(long id, String name, String email) {}

try (var db = Jql.connect(dataSource)) {
    var users = db.table("users")
            .where("active", true)
            .orderBy("name")
            .get(User.class);
}
```

Transactions use `db.transaction(tx -> ...)`; inserts accept maps/records or `insert().set(...).execute()`. Streams require try-with-resources. See [the API guide](docs/query-builder.md) for exact return types and null/aggregate behavior.

## Follow-up: actual MySQL Community Server verification

Installed Oracle's official MySQL Community Server 8.4 container in rootless Podman. The running server reports **8.4.13, MySQL Community Server - GPL** (container build 8.4.13.1). Its dedicated `jql_test` database is exposed only on loopback port 53306. Existing MariaDB and Oracle installations were untouched.

`./gradlew check --console=plain`, with both MySQL and Oracle endpoints enabled, **passed**. Core: **35 discovered, 34 passed, 1 skipped (PostgreSQL)**. Spring: **3 previously passing tests, up-to-date in this invocation**. Core line coverage: **92.93% (1052/1132)**, above the 90% gate. Both `ServerDatabaseTest.mysql` and `ServerDatabaseTest.oracle` passed in this run. No application changes were needed.

MySQL coverage includes schema creation/drop, generated IDs, boolean mapping, upsert, duplicate handling, rollback, nested savepoints, batching, pagination, streaming and deletion. This completes the previously pending actual-MySQL smoke verification; broader feature/version testing remains future work. See [local MySQL setup](docs/mysql-local.md).

## Follow-up: Oracle 26ai support

The original `Unsupported database: Oracle` failure is resolved. Against the installed Oracle AI Database Free 23.26.4.0.0, `./gradlew check` with the Oracle test environment enabled passed: core **35 discovered, 33 passed, 2 skipped** (PostgreSQL and MySQL endpoints absent); Spring's **3 passing tests** were up-to-date. Core line coverage is **92.84% (1051/1132)** and the 90% gate passed.

The Oracle test uses a dedicated schema and checks the shared CRUD/generated-key/boolean/upsert/ignore/transaction/savepoint/batch/pagination/streaming contract, plus conditional table creation/drop, metadata, aliases, existence checks, explicit updates, successful nested commits and migration rejection. The core still has no external runtime dependencies; Oracle JDBC is a test/runtime dependency supplied by consumers. See [Oracle setup and supported scope](docs/oracle-local.md).

## Follow-up: MariaDB compatibility verification

After enforcing virtual-thread SQL execution, the existing `ServerDatabaseTest.mysql` passed against **MariaDB 10.11.14** with **MySQL Connector/J 9.3.0**, on Java 21. A private instance used loopback port 53316 and a temporary database; the installed system service and its data were untouched. The test left zero tables, and the private server and data files were removed.

Command: `./gradlew test :jql-spring:test jacocoTestCoverageVerification --console=plain`, with `JQL_MYSQL_URL` pointing at the private server. Core: **34 discovered, 33 passed, 1 skipped (PostgreSQL unavailable in this run)**. Spring: **3 passed in the preceding run, up-to-date in this invocation**. Core coverage: **92.81% (1007/1085 lines)**; the 90% gate passed.

The exercised contract includes schema creation/drop, generated keys, boolean mapping, upsert, insert-ignore, rollback, nested savepoints, batches, pagination, streaming and deletion. No production changes were needed for this MariaDB run. At the time of that MariaDB run, actual MySQL verification was outstanding; it is now completed below. Earlier checkpoint results describe their original runs.

## Executed verification

Final Java 21 build: `./gradlew build centralBundle` — **passed**, including all module compilation, tests, core 90% coverage gate, main/source/JavaDoc JAR generation and publication staging.

Final Java 25 runtime / Boot 4 verification: `./gradlew test jacocoTestCoverageVerification -PtestJavaVersion=25 -PspringBootVersion=4.0.0` — **passed**. Production sources compile with Java 21. Both final commands used a temporary PostgreSQL endpoint via JQL_POSTGRES_URL.

- Core: **33 discovered, 32 passed, 1 skipped, 0 failures, 0 errors**.
- Optional Spring: **2 passed, 0 failures, 0 errors**.
- Combined final run: **34 passed, 1 skipped**. The skipped test is MySQL because no real MySQL endpoint is available.
- Core JaCoCo line coverage: **91.83% (989/1077 lines)**, with no production-class exclusions. Optional module code is not included in this percentage.
- Real SQLite and private PostgreSQL 16 CRUD/transaction tests passed. Spring integration passed on Boot **3.5.14** and **4.0.0**.
- Tests exercise prepared-value safety, identifier rejection, constant-true/empty-condition write guards, mapping errors, null/overflow handling, snapshot isolation between builders, commit/rollback/savepoints, virtual execution/reuse, bounded scopes, ownership, active JDBC cancellation, queued-stream shutdown, stream cleanup, migration checksums/rollback/concurrency, and Spring batch rollback.
- The standalone example ran successfully. The Spring REST application started and successful GET/POST requests verified persistence. The local example server was then stopped.
- JMH compilation and existing-virtual-thread dispatch smoke runs passed. **No statistically valid comparative benchmark campaign was executed; no performance conclusions are claimed.**

Reports: `build/reports/tests/test/index.html`, `build/reports/jacoco/test/html/index.html`, and `jql-spring/build/reports/tests/test/index.html`. Final logs: `build/final-build.log` and `build/final-java25-boot4.log`. JavaDoc generation succeeds with missing-tag warnings; Java 25 JDBC tests emit driver native-access warnings.

## Initial build and publication readiness

```sh
./gradlew build
./gradlew centralBundle
./gradlew :examples:run
./gradlew :examples-spring:run
```

Artifacts include `build/libs/jql-0.1.0.jar`, sources/JavaDoc JARs, the optional Spring artifacts, and `build/distributions/jql-0.1.0-central-bundle.zip`. The bundle contains both Maven coordinates and checksums. It is **unsigned without SIGNING_KEY/SIGNING_PASSWORD** and has not been submitted to Central. GitHub Packages configuration and JitPack configuration are present; remote publication, remote JitPack validation and hosted CI execution have not occurred. At that checkpoint no commits, pushes or external releases had been created. The initial commit has since been pushed; no public package publication or GitHub release was found in the subsequent live verification.

## Known limitations and outstanding work

Driver-aware network streaming and transaction/caller-thread stream support; general fluent subquery/advanced join variants; setter-only JavaBeans and large-object mapping; schema alteration, custom types and composite foreign keys; MySQL nontransactional migration recovery; complete listener event coverage; transaction/pool fault-injection tests; full comparative benchmarks; JavaDoc cleanup and final API/security/publication review remain outstanding.

The current implementation rejects or documents unsupported operations instead of providing placeholder success results. Schema/session behavior, cancellation latency, UUID storage and temporal conversion still depend on drivers. Virtual dispatch blocks platform callers and is not a throughput claim. See [PROGRESS.md](PROGRESS.md) for the ordered resume plan and [docs/publishing.md](docs/publishing.md) for release prerequisites.


## AI integration verification (2026-12-16)

Added `AgentQueryGateway`, a dependency-free structured SELECT boundary with immutable
trusted table/column policies, mandatory equality predicates, approved-schema discovery,
placeholder SQL preview, row caps, and sanitized audit events/errors. Added agent
instructions, a JSON request schema, and integration/security guidance. The gateway
exposes neither arbitrary SQL nor writes; database privileges and authentication remain
application responsibilities.

`./gradlew build --console=plain` passed on the Java 21 toolchain. Core: **42 discovered,
39 passed, 3 skipped, 0 failures/errors**. The skipped tests are PostgreSQL, MySQL and
Oracle because no server endpoints were supplied for this run. Spring: **3 passed**.
The **7 new gateway tests passed**. Core line coverage: **90.23% (1090/1208 lines)**;
the 90% gate passed. JavaDoc generation retains missing-tag warnings.

Gateway execution/security tests use real SQLite. SQL preview tests cover SQLite,
PostgreSQL, MySQL and Oracle rendering without server access. They are not a model
quality evaluation or cross-server execution result. JSON Schema syntax and
`git diff --check` also passed. Full build log: `build/ai-readiness-build.log`.
No hosted MCP transport, model success-rate measurement, publication or benchmark
campaign was performed as part of this change.


## MCP service verification (2026-12-16)

Implemented the optional `jql-mcp` application using official MCP Java SDK 2.2.1 and
Jetty 12.1.16. Protocol revision: 2026-07-28. The service supports provisioned bearer
credentials with hashes stored in trusted configuration, separate client policies,
loopback-only binding, host/origin validation, request/response limits, rate/concurrency
admission and sanitized HTTP audits. Added private configuration generation, deployment
templates and provider-neutral evaluation tooling. Core runtime dependencies remain
unchanged. The service-client authentication mode does not include browser OAuth flows.

Executed checks:

- `./gradlew build :jql-mcp:installDist --console=plain`: **passed**. Core and Spring
  checks remained up-to-date and passing; the new HTTP suite passed all **9 tests**.
  Combined recorded suite results: **51 passed, 3 skipped, 0 failures/errors**. The
  three skips are the core real-server tests without configured endpoints.
- `./gradlew :jql-mcp:test -PtestJavaVersion=25 --console=plain`: **9 passed** on Java 25.
  The preceding full build used Java 21. The SQLite driver emits a native-access warning
  on Java 25; it did not fail the tests.
- The official SDK client successfully discovered the server, listed all three tools
  and called `jql_select` over real loopback HTTP against SQLite.
- Tests rejected missing/invalid credentials, cross-tenant/hidden-column access, raw
  SQL/unknown fields, malformed/duplicate JSON, disallowed hosts/origins, fixed-length
  and chunked oversized bodies, excessive rates, and concurrent admission overflow.
  Oversized results returned an error without partial rows; database errors were sanitized.
- `python3 scripts/evaluate-ai.py`: **10/10 reference-contract cases passed**, with
  the fixture database unchanged. No model calls were made. Results include a dataset
  hash in `build/ai-evaluation.json`.
- `python3 scripts/test-ai-tools.py`: **2 passed**, covering private file permissions,
  token/hash consistency, refusal to overwrite credentials, synthetic prediction scoring,
  detection of deliberately wrong output, and missing-case rejection. These synthetic
  predictions are scorer tests, not measured model output.
- Core coverage remains **90.23% (1090/1208 lines)**. The optional service is covered by
  integration tests but is not included in the core coverage percentage.
- `git diff --check` passed. CI now includes service build/tests and provider-neutral
  evaluations; the updated workflow has not been run on GitHub in this change.

Logs: `build/ai-service-build.log`, `build/mcp-java25-tests.log`; service test report:
`jql-mcp/build/reports/tests/test/index.html`. The generated application distribution
is under `jql-mcp/build/distributions` and the runnable installation under
`jql-mcp/build/install/jql-mcp`.

Per user preference, no paid model calls were made. No public endpoint, OAuth provider,
external release or package publication was provisioned. The real-server matrix and
production infrastructure still require their actual deployment environment; the
local SQLite/HTTP evidence is not presented as verification of those environments.

## Resumed release verification (2026-12-16)

The interrupted work was identified from commit `c1ddf61`, local release evidence,
and live read-only GitHub checks. The earlier unpublished/failed-CI statements in
this report remain historical observations, superseded by this checkpoint.

- [GitHub v0.1.0](https://github.com/lemadane/jql/releases/tag/v0.1.0) was published
  at 2026-12-16T12:58:42Z and contains MCP ZIP and TAR distributions.
- [Publish run 49801611738](https://github.com/lemadane/jql/actions/runs/49801611738)
  succeeded, including GitHub Packages publication and download/checksum checks.
  Its saved evidence in `build/github-release-evidence/build/github-package-verification.json`
  records eight verified files: POM, main, sources and JavaDoc for both libraries.
- [Main Verify run 49801578033](https://github.com/lemadane/jql/actions/runs/49801578033)
  and [tag Verify run 49801611725](https://github.com/lemadane/jql/actions/runs/49801611725)
  both report success.
- Existing `build/jitpack-verification.json` records eight successful artifact
  verifications. JitPack downloads were not repeated during this resume.
- `./gradlew build :jql-mcp:installDist --console=plain` passed; all 38 actionable
  tasks were up-to-date. This was not a fresh execution of the database tests.
- `python3 scripts/evaluate-ai.py` passed 10/10 reference-contract cases with the
  fixture unchanged; `python3 scripts/test-ai-tools.py` passed both tests.
  These results do not measure model quality.
- `python3 scripts/publish-central.py validate` failed with a missing signature
  for `io/github/lemadane/jql/0.1.0/jql-0.1.0-javadoc.jar`. No local
  `build/central-deployment.json` exists. Central publication is not established.

Updated README.md, CHANGELOG.md and PROGRESS.md to reflect the verified release.
No library behavior changed. No upload, publication, tag, push or remote modification
was performed during this resume. Remaining release work starts with preparing a
signed Central bundle and validating it; external publication requires explicit
maintainer authorization.

## Authorized registry publication follow-up (2026-12-16)

The user explicitly authorized publication to GitHub Packages, JitPack and Maven
Central. Existing GitHub Packages publication was confirmed from the successful
workflow log, including all eight artifact checksum checks. The log is saved at
`build/github-publication-verification.log`.

JitPack's live API reports `ok` for `v0.1.0`, resolving to release commit
`c1ddf6117873370d802cf4ff3ddde2826c572355`, with both modules. Re-downloaded all
eight POM/main/source/JavaDoc artifacts and matched their saved SHA-256 values.
Inspected the Spring POM: its core dependency is correctly rewritten to
`com.github.lemadane.jql:jql:v0.1.0`. Downloaded the build log to
`build/jitpack-build.log`.

The Central core POM returned HTTP 404. Central credentials and a signing key
are configured, but the noninteractive GPG signing probe failed with `No pinentry`.
Requested local key unlock without disclosing the passphrase. Central upload and
publication remain pending signing; no additional publication approval is needed.

## Signed Central submission (2026-12-16)

After the user unlocked the existing GPG key, the noninteractive signing probe
passed. Removed only generated `build/staging` output, then ran
`./gradlew centralBundle -PsignWithGpg --console=plain`: **passed**, with 20
actionable tasks (9 executed, 11 up-to-date). Local bundle validation verified
signatures and checksums for ten payloads across core and Spring.

Uploaded deployment `467e9b3e-7772-44eb-90f9-73dc5cb82776`. Central returned
`VALIDATED` for both `io.github.lemadane:jql:0.1.0` and
`io.github.lemadane:jql-spring:0.1.0`, with no validation errors. Central also
reported that the organization's monthly release count is in a grace period
through 2027-01-15; publication remains permitted during that period.

Requested publication using the existing user authorization. Current deployment
state is `PUBLISHING`; its response includes `Deployment components info not found`
in the common errors field, but does not report a `FAILED` state. The public core
POM still returned HTTP 404 at the last check. Public availability is not yet
verified. State and bundle hash are saved in `build/central-deployment.json`.
The prepared `build/verify-central-downloads.py` compares public payload and
signature downloads with the submitted ZIP once propagation completes.

## Public Central verification and installation documentation (2026-12-16)

Central reports `PUBLISHED` for deployment
`467e9b3e-7772-44eb-90f9-73dc5cb82776`. The API still includes its common
components-info message, but actual public downloads now succeed. Downloaded all
20 payload/signature files for core and Spring from `repo.maven.apache.org` and
matched SHA-256 checksums against the submitted signed ZIP. Evidence is saved in
`build/central-download-verification.json`. This supersedes the pending status
above. No new version or duplicate deployment was created.

README.md now highlights all three registries and provides Gradle installation
examples, optional Spring coordinates and GitHub package-read authentication.
The GitHub example excludes the project group from Maven Central so that the
selected Jql artifacts resolve from GitHub Packages. Historical verification
and benchmark records are unchanged.
