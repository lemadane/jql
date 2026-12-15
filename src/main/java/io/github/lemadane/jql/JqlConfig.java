package io.github.lemadane.jql;

import io.github.lemadane.jql.dialect.SqlDialect;

/** Immutable execution configuration. A null dialect enables metadata detection. */
public record JqlConfig(ExecutionPolicy executionPolicy, int maxConcurrency,
        int queryTimeoutSeconds, SqlDialect dialect, io.github.lemadane.jql.listener.QueryListener listener) {
    /** Both policies execute SQL on virtual threads; thread-bound integrations disable lazy streams. */
    public enum ExecutionPolicy { VIRTUAL, VIRTUAL_THREAD_BOUND }
    public JqlConfig {
        java.util.Objects.requireNonNull(listener, "listener");
        if (executionPolicy == null) throw new IllegalArgumentException("Execution policy is required");
        if (maxConcurrency < 1 || queryTimeoutSeconds < 0)
            throw new IllegalArgumentException("Invalid concurrency or timeout");
    }
    /** Creates configuration without an observer. */
    public JqlConfig(ExecutionPolicy policy, int concurrency, int timeout, SqlDialect dialect) {
        this(policy, concurrency, timeout, dialect, event -> {});
    }
    /** Safe default: 32 database scopes, 30-second JDBC timeout, metadata detection. */
    public static JqlConfig defaults() { return new JqlConfig(ExecutionPolicy.VIRTUAL, 32, 30, null); }
}
