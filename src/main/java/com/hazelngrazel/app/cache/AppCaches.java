package com.hazelngrazel.app.cache;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;

/**
 * In-memory caches (Caffeine, configured in application.properties). Reads are cached; every write
 * clears the affected caches before it runs (so a failed, half-done write can't leave stale data)
 * and again after it succeeds (so a read that raced the write can't keep the old data).
 */
public final class AppCaches {

    public static final String PRODUCT_LIST = "productList";
    public static final String PRODUCT_BY_ID = "productById";
    public static final String FEATURED_PRODUCTS = "featuredProducts";
    public static final String CATEGORY_LIST = "categoryList";
    public static final String CATEGORY_BY_ID = "categoryById";
    public static final String GALLERY = "gallery";
    public static final String SETTINGS = "settings";
    public static final String USERS = "users";

    private AppCaches() {
    }

    /** Products changed. */
    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @Caching(evict = {
            @CacheEvict(cacheNames = { PRODUCT_LIST, PRODUCT_BY_ID, FEATURED_PRODUCTS }, allEntries = true, beforeInvocation = true),
            @CacheEvict(cacheNames = { PRODUCT_LIST, PRODUCT_BY_ID, FEATURED_PRODUCTS }, allEntries = true) })
    public @interface EvictProducts {
    }

    /** Categories changed. Products embed their category, so product caches are cleared too. */
    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @Caching(evict = {
            @CacheEvict(cacheNames = { CATEGORY_LIST, CATEGORY_BY_ID, PRODUCT_LIST, PRODUCT_BY_ID, FEATURED_PRODUCTS }, allEntries = true, beforeInvocation = true),
            @CacheEvict(cacheNames = { CATEGORY_LIST, CATEGORY_BY_ID, PRODUCT_LIST, PRODUCT_BY_ID, FEATURED_PRODUCTS }, allEntries = true) })
    public @interface EvictCategories {
    }

    /** Gallery images changed. */
    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @Caching(evict = {
            @CacheEvict(cacheNames = GALLERY, allEntries = true, beforeInvocation = true),
            @CacheEvict(cacheNames = GALLERY, allEntries = true) })
    public @interface EvictGallery {
    }

    /** Store settings changed. */
    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @Caching(evict = {
            @CacheEvict(cacheNames = SETTINGS, allEntries = true, beforeInvocation = true),
            @CacheEvict(cacheNames = SETTINGS, allEntries = true) })
    public @interface EvictSettings {
    }

    /** A user account (password, role) changed. */
    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @Caching(evict = {
            @CacheEvict(cacheNames = USERS, allEntries = true, beforeInvocation = true),
            @CacheEvict(cacheNames = USERS, allEntries = true) })
    public @interface EvictUsers {
    }
}
