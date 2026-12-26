package com.hazelngrazel.app.cache;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.hazelngrazel.app.d1.D1WriteEvent;

/**
 * Reads through the in-memory caches. Unlike {@code @Cacheable}:
 * <ul>
 * <li>simultaneous requests for the same missing data share ONE D1 request;</li>
 * <li>data read before a write is never cached after it, so a slow read can't bring old data back.</li>
 * </ul>
 * {@code @Cacheable(sync = true)} is avoided on purpose: it waits inside a lock, which on Java 21
 * blocks the carrier thread that all virtual-thread requests share.
 */
@Component
public class ReadThroughCache {

    private record Load(String cacheName, Object key, long writes) {
    }

    private final CacheManager cacheManager;
    private final AtomicLong writes = new AtomicLong();
    private final ConcurrentMap<Load, CompletableFuture<Object>> running = new ConcurrentHashMap<>();

    public ReadThroughCache(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    @EventListener(D1WriteEvent.class)
    public void onWrite() {
        writes.incrementAndGet();
    }

    /** Number of D1 writes so far: if it changes while loading, the loaded data may be old. */
    public long writeCount() {
        return writes.get();
    }

    /** Returns the cached value, or loads and caches it. */
    @SuppressWarnings("unchecked")
    public <T> T get(String cacheName, Object key, Supplier<T> loader) {
        Cache.ValueWrapper cached = cache(cacheName).get(key);
        return cached != null ? (T) cached.get() : refresh(cacheName, key, loader);
    }

    /** Loads the value and replaces the cached one; until then, readers keep getting the current one. */
    @SuppressWarnings("unchecked")
    public <T> T refresh(String cacheName, Object key, Supplier<T> loader) {
        long writesBefore = writes.get();
        Load load = new Load(cacheName, key, writesBefore);
        CompletableFuture<Object> mine = new CompletableFuture<>();
        CompletableFuture<Object> other = running.putIfAbsent(load, mine);
        if (other != null) {
            return (T) join(other);
        }
        try {
            T value = loader.get();
            if (writes.get() == writesBefore) {
                cache(cacheName).put(key, value);
            }
            mine.complete(value);
            return value;
        } catch (RuntimeException | Error e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            running.remove(load, mine);
        }
    }

    private Cache cache(String name) {
        Cache cache = cacheManager.getCache(name);
        if (cache == null) {
            throw new IllegalStateException("Cache not configured: " + name);
        }
        return cache;
    }

    /** Rethrows the loader's own exception, so API error messages stay the same. */
    private static Object join(CompletableFuture<Object> future) {
        try {
            return future.join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw e;
        }
    }
}
