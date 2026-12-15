package io.github.lemadane.jql.mapping;

import io.github.lemadane.jql.exception.MappingException;
import java.util.*;
import java.time.*;

/** Detached immutable row using JDBC column labels. */
public final class Row {
    private final Map<String, Object> values;
    /** Creates Row with the supplied configuration or immutable values. */
    public Row(Map<String, Object> values) {
        this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }
    /** Returns immutable column values. */
    public Map<String, Object> asMap() { return values; }
    /** Retrieves and converts a column label, case-insensitively. */
    public <T> T get(String label, Class<T> type) {
        for (var entry : values.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(label)) return TypeConverter.convert(entry.getValue(), type);
        }
        throw new MappingException("Missing column: " + label);
    }
    /** Retrieves a column as a String. */
    public String getString(String label) { return get(label, String.class); }
    /** Retrieves a column as a UUID. */
    public UUID getUUID(String label) { return get(label, UUID.class); }
    /** Retrieves a column as a LocalDateTime. */
    public LocalDateTime getLocalDateTime(String label) { return get(label, LocalDateTime.class); }
    /** Retrieves a column as a nullable Long. */
    public Long getLong(String label) { return get(label, Long.class); }
    /** Retrieves a column as a nullable Boolean. */
    public Boolean getBoolean(String label) { return get(label, Boolean.class); }
}
