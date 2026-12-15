package io.github.lemadane.jql.mapping;

import io.github.lemadane.jql.exception.MappingException;
import java.lang.reflect.*;
import java.util.*;

/** Classloader-safe reflection metadata for records and field-based POJOs. */
public final class ObjectMapper {
    private ObjectMapper() {}
    private record Metadata(Constructor<?> constructor, List<String> names, List<Class<?>> types,
            List<Field> fields, List<Method> accessors) {}
    private static final ClassValue<Metadata> CACHE = new ClassValue<>() {
        @Override protected Metadata computeValue(Class<?> type) {
            try {
                if (type.isRecord()) {
                    var components = type.getRecordComponents();
                    var names = new ArrayList<String>();
                    var types = new ArrayList<Class<?>>();
                    var accessors = new ArrayList<Method>();
                    for (var component : components) {
                        names.add(component.getName());
                        types.add(component.getType());
                        Method accessor = component.getAccessor();
                        accessor.setAccessible(true);
                        accessors.add(accessor);
                    }
                    var constructor = type.getDeclaredConstructor(types.toArray(Class<?>[]::new));
                    constructor.setAccessible(true);
                    return new Metadata(constructor, List.copyOf(names), List.copyOf(types), List.of(), List.copyOf(accessors));
                }
                var constructor = type.getDeclaredConstructor();
                constructor.setAccessible(true);
                var fields = new ArrayList<Field>();
                for (Class<?> current = type; current != Object.class; current = current.getSuperclass()) {
                    for (var field : current.getDeclaredFields()) {
                        if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic() || Modifier.isTransient(field.getModifiers())) continue;
                        field.setAccessible(true);
                        fields.add(field);
                    }
                }
                if (fields.stream().map(f -> normalize(f.getName())).distinct().count() != fields.size())
                    throw new MappingException("Ambiguous fields in " + type.getName());
                return new Metadata(constructor, fields.stream().map(Field::getName).toList(),
                        fields.stream().<Class<?>>map(Field::getType).toList(), List.copyOf(fields), List.of());
            } catch (ReflectiveOperationException | RuntimeException e) {
                throw new MappingException("Cannot inspect " + type.getName() + "; POJOs need a no-argument constructor", e);
            }
        }
    };
    /** Matches snake_case and camelCase names. */
    public static String normalize(String name) { return name.replace("_", "").toLowerCase(Locale.ROOT); }
    /** Maps a record or POJO, rejecting ambiguous labels and missing record components. */
    public static <T> T map(Row row, Class<T> type) {
        if (type == Map.class) return type.cast(row.asMap());
        if (type == Object.class || type.isPrimitive() || type.getName().startsWith("java.") || type.isEnum()) {
            if (row.asMap().size() != 1) throw new MappingException("Scalar mapping requires exactly one column");
            return TypeConverter.convert(row.asMap().values().iterator().next(), type);
        }
        Metadata metadata = CACHE.get(type);
        var columns = new HashMap<String, Object>();
        for (var entry : row.asMap().entrySet()) {
            String key = normalize(entry.getKey());
            if (columns.containsKey(key)) throw new MappingException("Ambiguous column: " + entry.getKey());
            columns.put(key, entry.getValue());
        }
        try {
            if (type.isRecord()) {
                Object[] args = new Object[metadata.names.size()];
                for (int i = 0; i < args.length; i++) {
                    String key = normalize(metadata.names.get(i));
                    if (!columns.containsKey(key)) throw new MappingException("Missing record component: " + metadata.names.get(i));
                    args[i] = TypeConverter.convert(columns.get(key), metadata.types.get(i));
                }
                return type.cast(metadata.constructor.newInstance(args));
            }
            Object result = metadata.constructor.newInstance();
            for (Field field : metadata.fields) {
                String key = normalize(field.getName());
                if (columns.containsKey(key)) {
                    if (Modifier.isFinal(field.getModifiers())) throw new MappingException("Cannot write final field " + field.getName());
                    field.set(result, TypeConverter.convert(columns.get(key), field.getType()));
                }
            }
            return type.cast(result);
        } catch (ReflectiveOperationException e) { throw new MappingException("Cannot map " + type.getName(), e); }
    }
    /** Extracts writable column values. Use selected fields to prevent mass assignment. */
    public static Map<String, Object> values(Object source, String... selected) {
        Objects.requireNonNull(source);
        var result = new LinkedHashMap<String, Object>();
        if (source instanceof Map<?, ?> map) {
            for (var entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String name)) throw new MappingException("Column names must be strings");
                result.put(name, entry.getValue());
            }
        } else {
            Metadata metadata = CACHE.get(source.getClass());
            try {
                for (int i = 0; i < metadata.names.size(); i++) {
                    String name = metadata.names.get(i).replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
                    Object value = source.getClass().isRecord() ? metadata.accessors.get(i).invoke(source) : metadata.fields.get(i).get(source);
                    result.put(name, value);
                }
            } catch (ReflectiveOperationException e) { throw new MappingException("Cannot extract object values", e); }
        }
        if (selected.length == 0) return result;
        var filtered = new LinkedHashMap<String, Object>();
        for (String name : selected) {
            if (!result.containsKey(name)) throw new MappingException("Unknown selected field: " + name);
            filtered.put(name, result.get(name));
        }
        return filtered;
    }
}
