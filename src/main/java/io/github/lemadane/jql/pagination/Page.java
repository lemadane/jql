package io.github.lemadane.jql.pagination;

import java.util.List;

/** One-based offset page. Empty results have zero last pages. */
public record Page<T>(List<T> items, long total, int currentPage, int perPage) {
    public Page { items = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(items)); }
    /** Returns the last page number, or zero for an empty result. */
    public long lastPage() { return total / perPage + (total % perPage == 0 ? 0 : 1); }
    /** Reports whether another page is available. */
    public boolean hasNext() { return currentPage < lastPage(); }
    /** Reports whether the page number is greater than one. */
    public boolean hasPrevious() { return currentPage > 1; }
}
