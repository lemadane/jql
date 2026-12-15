# Virtual threads, cancellation and streaming

A Jql instance owns one virtual-thread-per-task executor and a fair semaphore for database scopes. It never creates an executor per query and never pools virtual threads. Queries on existing virtual threads execute inline. Platform callers dispatch and synchronously wait. Transactions dispatch once for the whole callback. Both `VIRTUAL` and `VIRTUAL_THREAD_BOUND` require SQL execution on virtual threads; there is no platform-thread SQL policy.

The platform caller still occupies a blocked thread while waiting. This policy does not inherently increase throughput, reduce SQL latency, or replace pooling. The useful properties are a consistent blocking execution scope, inexpensive worker threads, and avoiding nested dispatch for existing virtual-thread callers. Dispatch has overhead and must be measured separately.

Java 21 virtual threads can pin carriers around synchronized/native driver paths. Driver/network behavior matters. Profile realistic workloads, including `-Djdk.tracePinnedThreads=full` on Java 21. Ordinary ThreadLocals, MDC, security context and Spring transaction context are not automatically copied. Start thread-bound transactions on a virtual thread. The Spring adapter rejects platform-thread transactions before dispatch.

Interrupted platform callers interrupt their worker and attempt Statement.cancel on the tracked statement. The caller waits for worker cleanup before returning and restores interrupted status. A driver that ignores timeout/cancellation can delay this indefinitely. This is preferable to returning a still-active connection to a pool. Existing-virtual-thread operations rely on JDBC timeout and driver interruption support; they do not have a second supervising worker.

## Streaming lifecycle

`stream` starts one managed virtual producer lazily on traversal. That producer owns connection, statement, ResultSet, mapping and cleanup. At most 32 detached rows are buffered by Jql, plus the current row and whatever the driver buffers. A slow consumer applies backpressure. Parallel splitting is disabled.

Always close the Stream with try-with-resources. Exhaustion and downstream traversal exceptions close resources automatically. Short-circuit operations such as findFirst/limit need explicit close. A terminal operation that deliberately avoids traversal may also need explicit close. Jql.close closes tracked streams before shutting down its executor.

Closing a stream interrupts/cancels the producer and waits for JDBC cleanup. Do not close Jql or its stream from a row-mapper callback. Streams are unavailable for thread-bound integration policy and transaction handles in this version; they would otherwise violate thread/transaction ownership.

The Java queue does not guarantee bounded driver memory. PostgreSQL commonly needs a positive fetch size in a transaction for server cursors; MySQL requires driver-specific cursor/streaming settings. This implementation does not yet configure those driver fetch modes. SQLite streaming is incrementally consumed. Network-driver fetch-size and transaction-aware streaming are outstanding requirements.

## Observability

A QueryListener receives eager SELECT and ordinary update/insert/delete events with placeholder SQL, execution and connection-acquisition nanoseconds, row counts and a failure flag. It gets no bindings or exception messages. Classify slow queries by duration in the listener. Listener RuntimeExceptions are ignored so telemetry cannot change database outcomes.

Current listener coverage does not include batch, MySQL generated-key or lazy-stream lifecycle events. Raw SQL and DDL defaults can contain literal text. Do not reenter Jql from an observer. Query timeouts use Statement.setQueryTimeout and are driver-dependent; SQLite's implementation primarily affects busy waits.
