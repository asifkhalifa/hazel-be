package com.hazelngrazel.app.cache;

import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/**
 * A whole table held in memory, in the API's sort order, so any page, filter or search is answered
 * without a D1 request. If the table has more than {@link #MAX_ROWS} rows, {@code complete} is
 * false and callers must query D1 instead.
 */
public record Snapshot<T>(List<T> rows, boolean complete) {

    public static final int MAX_ROWS = 500;

    /** Cache key of the snapshot, next to the per-query entries in the same cache. */
    public static final String KEY = "snapshot";

    /** The request that loads a snapshot. */
    public static final Pageable REQUEST = PageRequest.of(0, MAX_ROWS);

    public static <T> Snapshot<T> of(Page<T> page) {
        boolean complete = page.getTotalElements() <= MAX_ROWS;
        return new Snapshot<>(complete ? page.getContent() : List.of(), complete);
    }

    public Page<T> page(Predicate<T> filter, Pageable pageable) {
        List<T> matches = rows.stream().filter(filter).toList();
        int from = (int) Math.min(pageable.getOffset(), matches.size());
        int to = Math.min(from + pageable.getPageSize(), matches.size());
        return new PageImpl<>(matches.subList(from, to), pageable, matches.size());
    }

    /** Case-insensitive "contains"; a null filter matches everything. */
    public static boolean nameMatches(String value, String filter) {
        return filter == null
                || (value != null && value.toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT)));
    }
}
