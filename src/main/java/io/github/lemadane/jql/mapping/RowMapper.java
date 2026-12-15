package io.github.lemadane.jql.mapping;

/** Maps a detached row; no live JDBC resource escapes through Row. */
@FunctionalInterface
public interface RowMapper<T> {
    /** Maps one row. */
    T map(Row row);
}
