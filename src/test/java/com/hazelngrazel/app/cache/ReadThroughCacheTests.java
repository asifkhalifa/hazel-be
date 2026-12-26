package com.hazelngrazel.app.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

class ReadThroughCacheTests {

	private final ReadThroughCache cache = new ReadThroughCache(new ConcurrentMapCacheManager("c"));

	@Test
	void simultaneousReadsShareOneLoad() throws Exception {
		AtomicInteger loads = new AtomicInteger();
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		var first = CompletableFuture.supplyAsync(() -> cache.get("c", "k", () -> {
			loads.incrementAndGet();
			started.countDown();
			await(release);
			return "v";
		}));
		started.await();
		var second = CompletableFuture.supplyAsync(() -> cache.get("c", "k", () -> "load " + loads.incrementAndGet()));
		Thread.sleep(200);
		release.countDown();
		assertEquals("v", first.join());
		assertEquals("v", second.join());
		assertEquals(1, loads.get());
	}

	@Test
	void dataReadBeforeAWriteIsNotCached() {
		cache.get("c", "k", () -> {
			cache.onWrite();
			return "old";
		});
		assertEquals("new", cache.get("c", "k", () -> "new"));
	}

	@Test
	void failedLoadKeepsItsErrorAndIsRetried() {
		var error = assertThrows(RuntimeException.class, () -> cache.get("c", "k", () -> {
			throw new RuntimeException("Product not found");
		}));
		assertEquals("Product not found", error.getMessage());
		assertEquals("v", cache.get("c", "k", () -> "v"));
	}

	@Test
	void snapshotPagesLikeTheDatabase() {
		var all = Snapshot.of(new PageImpl<>(List.of("Cake", "Cookie", "Tart")));
		var page = all.page(name -> Snapshot.nameMatches(name, "C"), PageRequest.of(1, 1));
		assertEquals(List.of("Cookie"), page.getContent());
		assertEquals(2, page.getTotalElements());
		assertEquals(List.of(), all.page(name -> true, PageRequest.of(9, 10)).getContent());
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await();
		} catch (InterruptedException e) {
			throw new IllegalStateException(e);
		}
	}
}
