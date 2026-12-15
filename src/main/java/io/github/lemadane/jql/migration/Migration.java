package io.github.lemadane.jql.migration;

import io.github.lemadane.jql.schema.Schema;

/** Explicit reversible schema change, registered with a stable version and source checksum. */
public interface Migration {
    /** Applies the schema change. */
    void up(Schema schema);
    /** Reverses the schema change. */
    void down(Schema schema);
}
