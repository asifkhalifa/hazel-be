package com.hazelngrazel.app.d1;

/** Published after any INSERT/UPDATE/DELETE (or batch) is sent to D1, so caches can be refreshed. */
public record D1WriteEvent() {
}
