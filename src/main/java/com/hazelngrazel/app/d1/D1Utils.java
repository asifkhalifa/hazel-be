package com.hazelngrazel.app.d1;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Helpers for converting between SQLite row values and Java types. */
public final class D1Utils {

    private D1Utils() {
    }

    public static String now() {
        return LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
    }

    public static String formatDateTime(LocalDateTime value) {
        return value == null ? null : value.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
    }

    public static Long getLong(Map<String, Object> row, String column) {
        Object value = row.get(column);
        if (value == null) {
            return null;
        }
        if (value instanceof Number n) {
            return n.longValue();
        }
        return Long.parseLong(value.toString());
    }

    public static Integer getInt(Map<String, Object> row, String column) {
        Object value = row.get(column);
        if (value == null) {
            return null;
        }
        if (value instanceof Number n) {
            return n.intValue();
        }
        return Integer.parseInt(value.toString());
    }

    public static String getString(Map<String, Object> row, String column) {
        Object value = row.get(column);
        return value == null ? null : value.toString();
    }

    public static Boolean getBoolean(Map<String, Object> row, String column) {
        Object value = row.get(column);
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof Number n) {
            return n.intValue() != 0;
        }
        String text = value.toString();
        return "1".equals(text) || "true".equalsIgnoreCase(text);
    }

    public static BigDecimal getBigDecimal(Map<String, Object> row, String column) {
        Object value = row.get(column);
        return value == null ? null : new BigDecimal(value.toString());
    }

    public static LocalDateTime getDateTime(Map<String, Object> row, String column) {
        String value = getString(row, column);
        return value == null || value.isEmpty() ? null : LocalDateTime.parse(value);
    }

    /** Converts a Boolean to SQLite's 0/1 representation. */
    public static Integer toInt(Boolean value) {
        return value == null ? null : (value ? 1 : 0);
    }

    /** Converts a Boolean to SQLite's 0/1 representation, using the default when null. */
    public static int toInt(Boolean value, boolean defaultValue) {
        return value == null ? (defaultValue ? 1 : 0) : (value ? 1 : 0);
    }

    /** Concatenates query arguments with extra trailing arguments (e.g. LIMIT/OFFSET). */
    public static Object[] args(List<Object> base, Object... extra) {
        List<Object> all = new ArrayList<>(base);
        for (Object e : extra) {
            all.add(e);
        }
        return all.toArray();
    }

    /** Returns "?, ?, ?" with the given number of placeholders, for IN (...) clauses. */
    public static String placeholders(int count) {
        return String.join(", ", java.util.Collections.nCopies(count, "?"));
    }

    /** Builds an ORDER BY clause from a Pageable's Sort using an explicit property-to-column map. */
    public static String orderBy(Pageable pageable, Map<String, String> columnMap, String defaultOrder) {
        if (pageable == null || pageable.getSort().isUnsorted()) {
            return defaultOrder;
        }
        List<String> parts = new ArrayList<>();
        for (Sort.Order order : pageable.getSort()) {
            String column = columnMap.get(order.getProperty());
            if (column != null) {
                parts.add(column + (order.isAscending() ? " ASC" : " DESC"));
            }
        }
        return parts.isEmpty() ? defaultOrder : " ORDER BY " + String.join(", ", parts);
    }
}
