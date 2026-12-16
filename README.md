# Jql (Jekyll)

**SQL made simple for modern Java.**

**Version 0.1.0 is published on [Maven Central](https://central.sonatype.com/artifact/io.github.lemadane/jql/0.1.0), [GitHub Packages](https://github.com/lemadane/jql/packages), and [JitPack](https://jitpack.io/#lemadane/jql/v0.1.0).**

[Install the library](#install) · [Release downloads](https://github.com/lemadane/jql/releases/tag/v0.1.0)

```java
var db = Jql.connect(dataSource);

var users = db.table("users")
  .where("active", true)
  .orderBy("name")
  .get(User.class);
```

Jql is a Java 21 fluent JDBC library with no third-party core runtime dependencies. Supply your database's JDBC driver. It supports immutable query construction, prepared CRUD, record/field-based POJO mapping, transactions, pagination, streaming with a bounded Jql row queue, and an optional Spring adapter.

**Status:** core and optional Spring modules are published as version 0.1.0 in all three registries above. SQLite and PostgreSQL have been tested locally, and the MySQL integration smoke test passes against MariaDB 10.11.14 using MySQL Connector/J 9.3.0. Oracle Database Free 26ai also passes its integration contract. Actual MySQL Community Server 8.4.13 also passes the integration contract; CI service tests are included. The full requested scope is not finished. See [ENGINEERING_REPORT.md](ENGINEERING_REPORT.md) for recorded test results and coverage, and [PROGRESS.md](PROGRESS.md) for remaining work.

## Install

Use Java 21 or later and choose one registry. Supply the JDBC driver for your database; the examples below use SQLite.

### Maven Central (recommended)

No registry credentials or local publication are needed. [Core](https://central.sonatype.com/artifact/io.github.lemadane/jql/0.1.0) · [Spring adapter](https://central.sonatype.com/artifact/io.github.lemadane/jql-spring/0.1.0)

```groovy
repositories { mavenCentral() }
dependencies {
    implementation 'io.github.lemadane:jql:0.1.0'
    // Optional Spring transaction adapter:
    // implementation 'io.github.lemadane:jql-spring:0.1.0'
    runtimeOnly 'org.xerial:sqlite-jdbc:3.49.1.0'
}
```

### GitHub Packages

[Published packages](https://github.com/lemadane/jql/packages) use the same coordinates. Set `GITHUB_ACTOR` to your GitHub username and `GITHUB_TOKEN` to a token with package-read access; downloads require authentication.

```groovy
repositories {
    mavenCentral { content { excludeGroup 'io.github.lemadane' } }
    maven {
        url = uri('https://maven.pkg.github.com/lemadane/jql')
        content { includeGroup 'io.github.lemadane' }
        credentials {
            username = System.getenv('GITHUB_ACTOR')
            password = System.getenv('GITHUB_TOKEN')
        }
    }
}
dependencies {
    implementation 'io.github.lemadane:jql:0.1.0'
    // implementation 'io.github.lemadane:jql-spring:0.1.0'
    runtimeOnly 'org.xerial:sqlite-jdbc:3.49.1.0'
}
```

### JitPack

[JitPack release v0.1.0](https://jitpack.io/#lemadane/jql/v0.1.0) uses a different group and the `v`-prefixed Git tag as its version.

```groovy
repositories {
    mavenCentral()
    maven { url = uri('https://jitpack.io') }
}
dependencies {
    implementation 'com.github.lemadane.jql:jql:v0.1.0'
    // implementation 'com.github.lemadane.jql:jql-spring:v0.1.0'
    runtimeOnly 'org.xerial:sqlite-jdbc:3.49.1.0'
}
```

For publication procedures, see [the publishing guide](docs/publishing.md). The optional MCP application is available as ZIP/TAR files in the [GitHub release](https://github.com/lemadane/jql/releases/tag/v0.1.0).

## Build and try it

Install a Java 21 JDK; the Gradle wrapper supplies Gradle, and the build uses the Java 21 toolchain.

```sh
./gradlew build
./gradlew :examples:run
```

The Gradle example creates `examples/jql-example.db`. It uses the same executable for SQLite, PostgreSQL, or MySQL, selected with `JQL_URL`, `JQL_USER`, and `JQL_PASSWORD`. For local development, `./gradlew publishToMavenLocal` installs the artifacts locally; add `mavenLocal()` to your consuming project's repositories to use them.

## Ordinary synchronous Java

Import `io.github.lemadane.jql.Jql`. The opening example assumes an existing DataSource, a `users` table with `active` and `name` columns, and a matching `User` record. Close the Jql instance when its application-owned lifetime ends.

The following SQLite snippet creates its own table. Run it against a fresh `application.db`; repeating the insert with the same email violates the unique constraint.

```java
record User(long id, String name, String email) {}
record CreateUser(String name, String email) {}

try (var db = Jql.connect("jdbc:sqlite:application.db")) {
    db.schema()
      .createTableIfNotExists(
        "users",
        table -> {
          table.id();
          table.string("name", 100)
            .notNull();
          table.string("email")
            .unique()
            .notNull();
    });
    long id = db.table("users")
      .insertGetId(
        new CreateUser(
          "John",
          "johndoe@email.com"),
        Long.class);
    User user = db.table("users")
      .findOrFail(id, User.class);
    db.table("users")
      .where("id", id)
      .update()
      .set("name", "Lem")
      .execute();
}
```

Builders are immutable: use the value returned by fluent calls. DataSources supplied through `Jql.connect(dataSource)` stay open when Jql closes; `connectOwned` explicitly transfers ownership. Write filters are required unless you call `allowAll()`. Missing rows use `Optional`; failing retrieval methods throw `RecordNotFoundException`. SQL NULL aggregates use `Optional.empty()`.

These independent examples assume an open `db`, existing account rows with IDs 1 and 2 and a numeric `balance` column, and a `users` table matching `User`. Use the transaction handle `tx` for all operations in the transaction.

```java
db.transaction(tx -> {
    tx.table("accounts")
      .where("id", 1)
      .decrement("balance", 500);
    tx.table("accounts")
      .where("id", 2)
      .increment("balance", 500);
});
try (var users = db.table("users")
  .orderBy("id")
  .stream(User.class)) {
    users.forEach(System.out::println);
}
```

In every execution policy, SELECT, INSERT, UPDATE, DELETE, batches, schema operations, and migrations execute JDBC work on virtual threads:

- A platform-thread caller dispatches the database scope to a virtual thread and waits synchronously.
- An existing virtual-thread caller runs eager JDBC operations directly on that same thread.
- A transaction keeps its entire callback on one thread and one connection.
- A lazy stream uses a dedicated managed virtual-thread producer that owns its JDBC resources.

`VIRTUAL_THREAD_BOUND` is used by the optional Spring adapter. It also dispatches SQL to virtual threads, while preserving transactions already running on a virtual thread. Spring transactions on platform threads are rejected before Jql executes SQL; start the entire transaction on a virtual thread (for Boot web requests, enable `spring.threads.virtual.enabled=true`). Injecting a DataSource into ordinary `Jql.connect(dataSource)` alone does not provide Spring transaction participation. Query construction and `toSql()` do not dispatch JDBC work.

Always close streams, especially after early termination. Jql bounds its row queue, but JDBC drivers may buffer additional results; driver-specific server-cursor configuration is not yet implemented. Streams are currently unavailable on transaction handles and on thread-bound integration handles.

A platform caller still blocks while waiting. Virtual threads do not automatically improve throughput or make SQL faster. Connection pools remain useful; thread-local application context is not automatically propagated.

## AI integration

For AI coding agents, see [AGENTS.md](AGENTS.md). Applications can expose the
read-only `AgentQueryGateway` with table/column allowlists, mandatory tenant filters,
row limits and sanitized audit events. See [AI integration](docs/ai-integration.md)
for the structured tool contract and limits. The optional [MCP service](docs/mcp-service.md)
adds an authenticated HTTP endpoint, per-client policies, rate/concurrency controls,
and provider-neutral evaluation tooling. Build it with `./gradlew :jql-mcp:installDist`.
Model-quality scores require externally generated predictions; no paid model calls are made.

## Guides

- [Getting started and configuration](docs/getting-started.md)
- [Query builder and API reference](docs/query-builder.md)
- [Mapping](docs/mapping.md)
- [Transactions](docs/transactions.md)
- [Virtual threads and streaming](docs/virtual-threads.md)
- [Schema and migrations](docs/schema-migrations.md)
- [MySQL Community Server setup and testing](docs/mysql-local.md)
- [Oracle Database Free setup and support](docs/oracle-local.md)
- [Spring Boot integration](docs/spring-boot.md)
- [Benchmarking](docs/benchmarking.md)
- [Build, CI and publishing](docs/publishing.md)
- [Architecture](ARCHITECTURE.md)

Runnable examples: `:examples:run` (SQLite/PostgreSQL/MySQL and transactional CRUD), `:examples-spring:run` (Spring REST API). MIT licensed.
