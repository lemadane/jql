# Transactions

`transaction(Consumer<Jql>)` and `transactionResult(Function<Jql,T>)` acquire one connection and execute the whole callback in one scope/thread. Always use the provided `tx` handle inside the callback. Nested calls on that handle use JDBC savepoints and inherit outer settings. Savepoint support is delegated to the driver and failures retain their causes.

```java
long id = db.transactionResult(tx -> {
    long created = tx.table("users").insertGetId(input, Long.class);
    tx.table("audit").insert(Map.of("user_id", created, "action", "created"));
    return created;
});
```

`transactionResult(isolation, readOnly, callback)` accepts a JDBC isolation constant or null to keep the connection's setting. The database may reject unsupported isolation/read-only settings. Jql commits on success, rolls back on failure, and restores connection state. A rollback failure prevents auto-commit restoration and triggers best-effort connection abort. A savepoint recovery failure marks the outer transaction rollback-only. An uncertain commit outcome is never retried.

Transaction handles reject access after completion and from other threads. Root connection scopes cannot be reentered: use the transaction handle instead of the original db. Eager results are detached and safe to return. Lazy streams are currently rejected on transaction handles; use eager reads or chunking inside the transaction.

Do not start a Jql-managed transaction on an externally transactional connection. Spring-managed transactions require the optional adapter and Spring's transaction manager. See [spring-boot.md](spring-boot.md). JDBC restoration/abort remains subject to driver behavior; review pool handling of broken connections before production deployment.
