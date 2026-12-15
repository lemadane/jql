package io.github.lemadane.jql.mapping;

import io.github.lemadane.jql.exception.MappingException;
import java.math.*;
import java.sql.*;
import java.time.*;
import java.util.*;

/** Strict scalar conversions shared by object and scalar mapping. */
public final class TypeConverter {
    private TypeConverter() {}
    /** Converts a JDBC value, rejecting null primitives and lossy integral conversions. */
    public static <T> T convert(Object value, Class<T> target) {
        Object converted = convertValue(value, target);
        if (target.isPrimitive()) {
            @SuppressWarnings("unchecked") T primitive = (T) converted;
            return primitive;
        }
        return target.cast(converted);
    }
    private static Object convertValue(Object value, Class<?> type) {
        if (value == null) {
            if (type.isPrimitive()) throw new MappingException("SQL NULL cannot map to " + type.getName());
            return null;
        }
        if (type.isInstance(value)) return value;
        try {
            if (type == String.class) return value.toString();
            if (type == UUID.class) return UUID.fromString(value.toString());
            if (type == boolean.class || type == Boolean.class) {
                String text = value.toString();
                if (text.equalsIgnoreCase("true") || text.equals("1")) return true;
                if (text.equalsIgnoreCase("false") || text.equals("0")) return false;
                throw new IllegalArgumentException("Not a boolean");
            }
            if (type == char.class || type == Character.class) {
                if (value.toString().length() != 1) throw new IllegalArgumentException("Not one character");
                return value.toString().charAt(0);
            }
            if (type.isEnum()) {
                for (Object constant : type.getEnumConstants()) {
                    if (((Enum<?>) constant).name().equals(value.toString())) return constant;
                }
                throw new IllegalArgumentException("Unknown enum constant");
            }
            if (Number.class.isAssignableFrom(type) || type.isPrimitive()) {
                BigDecimal number = new BigDecimal(value.toString());
                if (type == BigDecimal.class) return number;
                if (type == BigInteger.class) return number.toBigIntegerExact();
                if (type == Long.class || type == long.class) return number.longValueExact();
                if (type == Integer.class || type == int.class) return number.intValueExact();
                if (type == Short.class || type == short.class) return number.shortValueExact();
                if (type == Byte.class || type == byte.class) return number.byteValueExact();
                if (type == Double.class || type == double.class) {
                    double result = number.doubleValue();
                    if (!Double.isFinite(result)) throw new ArithmeticException("Overflow");
                    return result;
                }
                if (type == Float.class || type == float.class) {
                    float result = number.floatValue();
                    if (!Float.isFinite(result)) throw new ArithmeticException("Overflow");
                    return result;
                }
            }
            String text = value.toString().replace(' ', 'T');
            if (type == LocalDate.class) return value instanceof java.sql.Date d ? d.toLocalDate() : LocalDate.parse(text);
            if (type == LocalTime.class) return value instanceof Time t ? t.toLocalTime() : LocalTime.parse(text);
            if (type == LocalDateTime.class) return value instanceof Timestamp t ? t.toLocalDateTime() : LocalDateTime.parse(text);
            if (type == OffsetDateTime.class) return OffsetDateTime.parse(text);
            if (type == Instant.class) {
                if (value instanceof Timestamp t) return t.toInstant();
                if (value instanceof OffsetDateTime t) return t.toInstant();
                return Instant.parse(text);
            }
        } catch (RuntimeException e) {
            throw new MappingException("Cannot convert " + value.getClass().getName() + " to " + type.getName(), e);
        }
        throw new MappingException("Unsupported conversion from " + value.getClass().getName() + " to " + type.getName());
    }
}
