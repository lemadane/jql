package io.github.lemadane.jql.pagination;

import java.util.*;

/** Ascending unique-primary-key page. Pass nextCursor back unchanged to fetch the next page. */
public record CursorPage<T>(List<T> items, Optional<Object> nextCursor, boolean hasNext) {
    public CursorPage { items = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(items)); Objects.requireNonNull(nextCursor); }
}
