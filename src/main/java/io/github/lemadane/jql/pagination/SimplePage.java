package io.github.lemadane.jql.pagination;

import java.util.List;

/** Offset page with one extra row used to detect continuation, without a count query. */
public record SimplePage<T>(List<T> items, int currentPage, int perPage, boolean hasNext) {
    public SimplePage { items = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(items)); }
    /** Reports whether the page number is greater than one. */
    public boolean hasPrevious() { return currentPage > 1; }
}
