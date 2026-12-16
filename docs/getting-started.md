# Getting started and database configuration

Jql requires Java 21 or newer, without preview flags. Compile with the Gradle Java 21 toolchain. The core Maven artifact has no runtime dependencies. A JDBC driver is an application dependency.

```java
try (var db = Jql.connect(dataSource)) {
    var rows = db.table("users").get();
}
```

`connect(DataSource)` never closes the supplied DataSource. This works with standard connection pools without a pool-specific dependency. `connectOwned(source, config)` explicitly transfers ownership of an AutoCloseable DataSource. Jql closes every borrowed connection through its normal JDBC close operation.

`connect(url)` and `connect(url, username, password)` use DriverManager. They acquire a new connection per independent operation and do not implement pooling. Use a file-backed SQLite URL; a plain `jdbc:sqlite::memory:` creates a separate database per connection and is unsuitable for the default connection lifecycle.

```java
var config = new JqlConfig(
        JqlConfig.ExecutionPolicy.VIRTUAL,
        16,
        30,
        SqlDialect.POSTGRESQL
);
var db = Jql.connect(dataSource, config);
```

The settings are execution policy, maximum active database scopes, JDBC query timeout in seconds, and dialect. A null dialect triggers metadata detection at connection initialization. A fifth optional argument accepts a QueryListener. A timeout of zero uses the driver's unlimited behavior. Timeout enforcement and cancellation depend on the driver.

Built-in dialects cover PostgreSQL, MySQL, SQLite and Oracle 26ai. See [Oracle support and limits](oracle-local.md). A custom implementation may implement `SqlDialect`. Unsupported databases fail explicitly at detection. MySQL FULL JOIN and SQLite RIGHT/FULL JOIN are rejected conservatively before execution. SQLite parameter limits use a portable conservative bound of 999.

## Examples

```sh
./gradlew :examples:run
JQL_URL=jdbc:postgresql://localhost:5432/example JQL_USER=example ./gradlew :examples:run
JQL_URL=jdbc:mysql://localhost:3306/example JQL_USER=example ./gradlew :examples:run
```

Supply passwords through an environment variable or a configured DataSource, never committed files. The standalone executable creates only `jql_example_users`; repeated runs upsert the same example email. Its transaction is a runnable transactional CRUD example.

Use a dedicated example database. SQLite connection PRAGMAs (including foreign-key enforcement), MySQL session options, PostgreSQL search paths, pooling and driver-specific temporal/UUID settings remain application/DataSource configuration responsibilities in this implementation.
