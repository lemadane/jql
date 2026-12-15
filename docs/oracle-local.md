# Local Oracle Database Free

Oracle AI Database 26ai Free, version 23.26.4.0.0, is installed in a rootless Podman container from Oracle's official `container-registry.oracle.com/database/free:latest` image. No paid edition was installed. The Ubuntu host itself was not converted into a native Oracle installation.

- Container: `jql-oracle-free`
- Persistent volume: `jql-oracle-free-data`
- Endpoint: `127.0.0.1:1521`, service `FREEPDB1`
- JDBC URL: `jdbc:oracle:thin:@//127.0.0.1:1521/FREEPDB1`
- Administrator: `system`
- Administrator password: `~/.config/jql/oracle-free-admin-password` (mode 0600); also stored in Podman secret `jql_oracle_pwd`. Do not commit or print it in logs.
- Image digest: `container-registry.oracle.com/database/free@sha256:0f2792015eec52d167244eddfba8ab2e333bbf76a824a5615d2095f84a2b1740`

Manage the database as the same local user that installed it:

```sh
podman ps --filter name=jql-oracle-free
podman logs --tail 30 jql-oracle-free
podman stop --time 120 jql-oracle-free
podman start jql-oracle-free
```

The data volume persists across stops and starts. Automatic startup at host boot was not configured. The port is bound only to loopback.

## Verification

A Java 21 probe using the Oracle JDBC driver bundled with the official image connected successfully and executed `SELECT 1 FROM DUAL`. The driver reported Oracle AI Database 26ai Free Release 23.26.4.0.0.

Jql now detects Oracle and includes an Oracle 26ai dialect. The integration contract covers generated keys, native booleans, CRUD, MERGE upserts, duplicate-tolerant inserts, commit/rollback, nested savepoints, batches, pagination, streaming, aliases and schema metadata. SQL continues to run on virtual threads.

The local tests use the dedicated `JQL_TEST` schema with `CREATE SESSION`, `CREATE TABLE`, `CREATE SEQUENCE` and a 100 MB USERS quota. Its password is stored in `~/.config/jql/oracle-test-password` with mode 0600. The original read-only installation probe remains under ignored `build/oracle-verification/`.

## Application configuration

Supply Oracle's JDBC driver at runtime (the core remains dependency-free):

```groovy
runtimeOnly 'com.oracle.database.jdbc:ojdbc11:23.26.0.0.0'
```

```java
try (var db = Jql.connect("jdbc:oracle:thin:@//localhost:1521/FREEPDB1", user, password)) {
    var rows = db.query("SELECT 1 FROM DUAL").get(Integer.class);
}
```

Set `JQL_ORACLE_URL`, `JQL_ORACLE_USER`, and `JQL_ORACLE_PASSWORD` to enable `ServerDatabaseTest.oracle`, then run `./gradlew check`. Keep credentials outside source control. PostgreSQL and MySQL service tests remain independently configured.

## Scope and limits

This dialect targets Oracle 26ai; older Oracle releases are not verified. Oracle DDL commits implicitly, so do not run schema changes inside application transactions. The migration manager rejects Oracle until nontransactional DDL recovery is implemented. Empty/default-only inserts and standalone TIME columns are explicitly unsupported. Oracle stores empty strings as NULL. Large-object mapping still has the library's existing limitations.

Upsert uses MERGE with explicit conflict columns present in the inserted values; Oracle does not permit updating those conflict columns. Concurrent conflicting inserts may still raise a unique-constraint error. Duplicate-tolerant inserts catch only Oracle's duplicate-key exception and preserve other failures. Nested transactions use savepoints; Oracle does not support releasing individual savepoints, so they remain until transaction completion. Table/column names created by Jql are quoted and case-sensitive.

Official installation source: https://www.oracle.com/database/free/get-started/
