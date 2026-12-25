package com.hazelngrazel.app.cache;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Page;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.hazelngrazel.app.d1.D1WriteEvent;
import com.hazelngrazel.app.dto.ProductResponse;
import com.hazelngrazel.app.serviceI.CategoryServiceI;
import com.hazelngrazel.app.serviceI.GalleryServiceI;
import com.hazelngrazel.app.serviceI.ProductServiceI;
import com.hazelngrazel.app.serviceI.SettingsServiceI;

import jakarta.annotation.PreDestroy;

/**
 * Keeps the data the website asks for most already in memory, so visitors rarely wait for
 * Cloudflare D1:
 * <ul>
 * <li>on startup, loads it (in parallel, without delaying startup);</li>
 * <li>shortly after any write to D1, reloads it with the new data;</li>
 * <li>every few minutes, reloads it so it never expires.</li>
 * </ul>
 * The queries below use the same parameters the frontend pages send.
 */
@Component
public class CacheWarmer {

    private static final Logger log = LoggerFactory.getLogger(CacheWarmer.class);

    /** Caches holding website data (not the user/login cache). */
    private static final List<String> DATA_CACHES = List.of(
            AppCaches.PRODUCT_LIST, AppCaches.PRODUCT_BY_ID, AppCaches.FEATURED_PRODUCTS,
            AppCaches.CATEGORY_LIST, AppCaches.CATEGORY_BY_ID, AppCaches.GALLERY, AppCaches.SETTINGS);

    private final ProductServiceI products;
    private final CategoryServiceI categories;
    private final GalleryServiceI gallery;
    private final SettingsServiceI settings;
    private final CacheManager cacheManager;
    private final ExecutorService ioExecutor;

    /** One refresh at a time, in order. */
    private final ScheduledExecutorService refresher = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "cache-warmer");
        t.setDaemon(true);
        return t;
    });
    private final AtomicLong writeCount = new AtomicLong();
    private final AtomicBoolean refreshScheduled = new AtomicBoolean();

    public CacheWarmer(ProductServiceI products, CategoryServiceI categories, GalleryServiceI gallery,
            SettingsServiceI settings, CacheManager cacheManager, @Qualifier("ioExecutor") ExecutorService ioExecutor) {
        this.products = products;
        this.categories = categories;
        this.gallery = gallery;
        this.settings = settings;
        this.cacheManager = cacheManager;
        this.ioExecutor = ioExecutor;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        refresher.execute(this::warm);
    }

    /** A write reached D1: reload shortly, once the write's own cache clearing has finished. */
    @EventListener(D1WriteEvent.class)
    public void onWrite() {
        writeCount.incrementAndGet();
        if (refreshScheduled.compareAndSet(false, true)) {
            refresher.schedule(() -> {
                refreshScheduled.set(false);
                refresh();
            }, 500, TimeUnit.MILLISECONDS);
        }
    }

    /** Reload before the cached data expires (cache entries live 30 minutes). */
    @Scheduled(initialDelayString = "${app.cache.refresh-minutes:20}",
            fixedDelayString = "${app.cache.refresh-minutes:20}", timeUnit = TimeUnit.MINUTES)
    public void periodicRefresh() {
        refresher.execute(this::refresh);
    }

    /**
     * Clears the website caches and loads them again. If another write arrives while loading,
     * the loaded data may already be old, so it repeats (at most 3 times).
     */
    private void refresh() {
        for (int attempt = 0; attempt < 3; attempt++) {
            long writesBefore = writeCount.get();
            DATA_CACHES.forEach(name -> {
                Cache cache = cacheManager.getCache(name);
                if (cache != null) {
                    cache.clear();
                }
            });
            warm();
            if (writeCount.get() == writesBefore) {
                return;
            }
        }
    }

    /** Loads the frontend's common requests into the cache, all at the same time. */
    private void warm() {
        long start = System.nanoTime();
        List<Runnable> loads = List.of(
                // Home page
                products::getFeaturedProducts,
                // Public products page, product details "you may also like"
                () -> products.getAllProducts(0, 100, "ACTIVE", null),
                () -> products.getAllProducts(0, 5, "ACTIVE", null),
                // Admin dashboard (all products; also fills each product's detail page) and product list
                () -> cacheEachProduct(products.getAllProducts(0, 100, null, null)),
                () -> products.getAllProducts(0, 10, null, null),
                // Categories: public products page, admin dashboard, admin list and product form
                () -> categories.getAllCategories(0, 100, "ACTIVE", null),
                () -> categories.getAllCategories(0, 100, null, null),
                () -> categories.getAllCategories(0, 10, null, null),
                // Gallery: public page, admin dashboard, admin gallery
                () -> gallery.getAllImages(false, 0, 15),
                () -> gallery.getAllImages(null, 0, 100),
                () -> gallery.getAllImages(null, 0, 8),
                // Store settings
                settings::getSettings);

        CompletableFuture<?>[] running = loads.stream()
                .map(load -> CompletableFuture.runAsync(load, ioExecutor).exceptionally(e -> {
                    log.warn("Cache warm-up query failed: {}", e.getMessage());
                    return null;
                }))
                .toArray(CompletableFuture[]::new);
        CompletableFuture.allOf(running).join();
        log.info("Cache warmed in {} ms", (System.nanoTime() - start) / 1_000_000);
    }

    /** The full product list already has every product's details: reuse them for the detail pages. */
    private void cacheEachProduct(Page<ProductResponse> page) {
        Cache byId = cacheManager.getCache(AppCaches.PRODUCT_BY_ID);
        if (byId != null) {
            page.getContent().forEach(product -> byId.put(product.getProductId(), product));
        }
    }

    @PreDestroy
    public void stop() {
        refresher.shutdownNow();
    }
}
