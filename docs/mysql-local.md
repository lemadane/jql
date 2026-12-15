# Local MySQL Community Server

Actual MySQL Community Server 8.4.13 (image build 8.4.13.1) is installed in a rootless Podman container from Oracle's official `container-registry.oracle.com/mysql/community-server:8.4` image. It is separate from the system MariaDB service and the Oracle Database Free container.

- Container: `jql-mysql84`
- Persistent volume: `jql-mysql84-data`
- Address: `127.0.0.1:53306`
- Database: `jql_test`
- Test user: `jql_test` (privileges limited to the test database)
- Test password: `~/.config/jql/mysql-test-password` (mode 0600)
- Administrator password: `~/.config/jql/mysql-admin-password` (mode 0600)
- Podman secrets: `jql_mysql_test`, `jql_mysql_admin`
- Image digest: `sha256:c01dbe11c31f1a0c417eac202afbfba98b2a6fdbfd023eabe4f50c326f1ff55c`

```sh
podman ps --filter name=jql-mysql84
podman logs --tail 20 jql-mysql84
podman stop --time 120 jql-mysql84
podman start jql-mysql84
```

The port is bound only to loopback. Data persists across stops and starts; automatic host-boot startup is not configured. Initialization required setting the new volume's owner to the image's mysql UID/GID (27:27).

## Testing

The existing `ServerDatabaseTest.mysql` passed using MySQL Connector/J 9.3.0 on Java 21. It covers schema creation/drop, generated keys, booleans, upsert, duplicate handling, rollback, nested savepoints, batches, pagination, streaming and deletes. No application fixes were necessary.

Set `JQL_MYSQL_URL` to a JDBC URL for this database, including the test user and password, then run `./gradlew check --rerun-tasks`. The local test used `allowPublicKeyRetrieval=true&useSSL=false` on this loopback-only connection; do not treat those settings as a remote deployment configuration. Keep credentials outside source control and logs.

The same run also enabled the Oracle test. PostgreSQL was skipped because its endpoint was not configured. See ENGINEERING_REPORT.md for exact counts and coverage. This confirms the integration contract on MySQL 8.4.13, not every MySQL feature or version.

Official distribution instructions: https://dev.mysql.com/doc/refman/8.4/en/docker-mysql-getting-started.html
