package io.github.lemadane.jql.listener;

/** Optional observer. Bindings and exception messages are deliberately omitted. Do not reenter Jql. */
@FunctionalInterface
public interface QueryListener {
    /** Receives timing and row counts; observer runtime failures cannot change query outcomes. */
    void onQuery(QueryEvent event);
    /** SQL retains placeholders. Raw SQL and schema defaults may contain application-authored literals. */
    record QueryEvent(String sql, long executionNanos, long acquisitionNanos, long rows, boolean failed) {}
}
