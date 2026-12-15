# Spring Boot integration

The core library accepts any DataSource and has no Spring dependency. Injecting a DataSource into `Jql.connect(dataSource)` alone does **not** make Jql participate in @Transactional methods.

The optional `jql-spring` module provides `SpringJql.connect(dataSource)` and Boot auto-configuration. It uses TransactionAwareDataSourceProxy for transaction-bound acquisition/release and executes SQL on virtual threads. The original DataSource stays externally owned. Boot creates a Jql bean when a DataSource exists and the application has not supplied Jql.

```java
@Bean
public Jql jql(DataSource dataSource) {
    return SpringJql.connect(dataSource);
}
```

Use Spring @Transactional/TransactionTemplate for Spring-managed transactions, starting the entire transaction on a virtual thread. Platform-thread transactions are rejected before Jql executes SQL, because their thread-bound context cannot safely move to a worker. Calls outside a Spring transaction dispatch automatically. For Boot web requests, set `spring.threads.virtual.enabled=true` (enabled in the REST sample); background and scheduled callers must also start transactions on virtual threads. Do not nest `db.transaction` inside them: Jql rejects already-transactional connections. TransactionTemplate integration tests verify commit, rollback and thread preservation; application-context tests verify auto-configuration wiring. CI runs these against Boot 3.5.14 and 4.0.0. See PROGRESS.md for locally executed versions.

```sh
./gradlew :examples-spring:run
curl http://localhost:8080/users
curl -H 'Content-Type: application/json' -d '{"name":"Lemuel","email":"lemuel@example.com"}' http://localhost:8080/users
```

The REST sample is a local development application with SQLite and a bounded list endpoint. It is not an authenticated production service. The optional module is staged as `io.github.lemadane:jql-spring:0.1.0`; it has not been published. Use a project dependency or publishToMavenLocal during development.
