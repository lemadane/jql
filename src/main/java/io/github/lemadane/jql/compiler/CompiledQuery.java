package io.github.lemadane.jql.compiler;

import java.util.*;

/** SQL with placeholders and ordered, immutable bindings. Values may be null. */
public record CompiledQuery(String sql, List<Object> bindings) {
    public CompiledQuery {
        Objects.requireNonNull(sql);
        bindings = Collections.unmodifiableList(new ArrayList<>(bindings));
    }
}
