package com.hazelngrazel.app.cache;

/**
 * Cache keys for list endpoints. Requests that return the same data share one key, e.g.
 * "status=" and no status at all, or "ACTIVE" and "active", or a name with extra spaces.
 */
public final class CacheKeys {

    private CacheKeys() {
    }

    /** Key for paged product/category lists filtered by status and name. */
    public static String list(int page, int size, String status, String name) {
        String statusKey = (status == null || status.isBlank())
                ? "ALL"
                : (status.trim().equalsIgnoreCase("DISABLED") ? "DISABLED" : "ACTIVE");
        String nameKey = name == null ? "" : name.trim().toLowerCase();
        return page + ":" + size + ":" + statusKey + ":" + nameKey;
    }
}
