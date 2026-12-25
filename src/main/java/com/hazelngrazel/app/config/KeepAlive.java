package com.hazelngrazel.app.config;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Render's free plan puts the server to sleep after 15 minutes without requests; the next visitor
 * then waits up to a minute. If KEEP_ALIVE_URL is set (e.g. https://hazel-be.onrender.com/health),
 * this calls it every 10 minutes so the server stays awake. Off when the URL is empty.
 */
@Component
public class KeepAlive {

    private static final Logger log = LoggerFactory.getLogger(KeepAlive.class);

    private final String url;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public KeepAlive(@Value("${app.keep-alive-url:}") String url) {
        this.url = url == null ? "" : url.trim();
        if (!this.url.isEmpty()) {
            log.info("Keep-alive ping enabled: {}", this.url);
        }
    }

    @Scheduled(initialDelay = 1, fixedDelay = 10, timeUnit = TimeUnit.MINUTES)
    public void ping() {
        if (url.isEmpty()) {
            return;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).GET().build();
            int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            log.debug("Keep-alive ping {} -> {}", url, status);
        } catch (Exception e) {
            log.warn("Keep-alive ping failed: {}", e.getMessage());
        }
    }
}
