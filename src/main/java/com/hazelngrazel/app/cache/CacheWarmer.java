package com.hazelngrazel.app.cache;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.hazelngrazel.app.d1.D1WriteEvent;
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
 * Reloading replaces the data in place, so visitors never find an empty cache because of it.
 */
@Component
public class CacheWarmer {

    private static final Logger log = LoggerFactory.getLogger(CacheWarmer.class);

    private final ProductServiceI products;
    private final CategoryServiceI categories;
    private final GalleryServiceI gallery;
    private final SettingsServiceI settings;
    private final ReadThroughCache cache;
    private final ExecutorService ioExecutor;

    /** One refresh at a time, in order. */
    private final ScheduledExecutorService refresher = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "cache-warmer");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean refreshScheduled = new AtomicBoolean();

    public CacheWarmer(ProductServiceI products, CategoryServiceI categories, GalleryServiceI gallery,
            SettingsServiceI settings, ReadThroughCache cache, @Qualifier("ioExecutor") ExecutorService ioExecutor) {
        this.products = products;
        this.categories = categories;
        this.gallery = gallery;
        this.settings = settings;
        this.cache = cache;
        this.ioExecutor = ioExecutor;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        refresher.execute(this::refresh);
    }

    /** A write reached D1: reload shortly, once the write's own cache clearing has finished. */
    @EventListener(D1WriteEvent.class)
    public void onWrite() {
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

    /** Reloads everything. If a write arrives meanwhile, the data may already be old: repeat (at most 3 times). */
    private void refresh() {
        for (int attempt = 0; attempt < 3; attempt++) {
            long writesBefore = cache.writeCount();
            load();
            if (cache.writeCount() == writesBefore) {
                return;
            }
        }
    }

    /** One D1 request each for products, categories, gallery and settings, all at the same time. */
    private void load() {
        long start = System.nanoTime();
        List<Runnable> loads = List.of(products::refreshCache, categories::refreshCache, gallery::refreshCache,
                settings::refreshCache);
        CompletableFuture<?>[] running = loads.stream()
                .map(load -> CompletableFuture.runAsync(load, ioExecutor).exceptionally(e -> {
                    log.warn("Cache refresh query failed: {}", e.getMessage());
                    return null;
                }))
                .toArray(CompletableFuture[]::new);
        CompletableFuture.allOf(running).join();
        log.info("Cache warmed in {} ms", (System.nanoTime() - start) / 1_000_000);
    }

    @PreDestroy
    public void stop() {
        refresher.shutdownNow();
    }
}
