package com.hazelngrazel.app.d1;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Minimal client for the Cloudflare D1 HTTP API.
 * See https://developers.cloudflare.com/api/resources/d1/subresources/database/methods/query/
 */
@Component
public class D1Client {

    private final RestClient restClient;
    private final String accountId;
    private final String databaseId;
    private final ApplicationEventPublisher events;

    public D1Client(RestClient.Builder builder,
                    @Value("${cloudflare.api-token}") String apiToken,
                    @Value("${cloudflare.account-id}") String accountId,
                    @Value("${cloudflare.d1.database-id}") String databaseId,
                    @Value("${cloudflare.api-base-url:https://api.cloudflare.com/client/v4}") String baseUrl,
                    ApplicationEventPublisher events) {
        this.restClient = builder
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + apiToken)
                .defaultHeader("Content-Type", "application/json")
                .build();
        this.accountId = accountId;
        this.databaseId = databaseId;
        this.events = events;
    }

    /** Runs a query and returns the returned rows as column-name to value maps. */
    public List<Map<String, Object>> query(String sql, Object... params) {
        D1Result result = run(sql, params);
        List<Map<String, Object>> rows = result.results();
        return rows == null ? List.of() : rows;
    }

    /** Runs a query and returns the first column of the first row as a long. */
    public long queryForLong(String sql, Object... params) {
        List<Map<String, Object>> rows = query(sql, params);
        if (rows.isEmpty() || rows.get(0).isEmpty()) {
            return 0L;
        }
        Object value = rows.get(0).values().iterator().next();
        return value instanceof Number n ? n.longValue() : 0L;
    }

    /** Runs an INSERT/UPDATE/DELETE and returns the number of changed rows. */
    public int execute(String sql, Object... params) {
        int changed = changes(run(sql, params));
        events.publishEvent(new D1WriteEvent());
        return changed;
    }

    /** Runs an INSERT and returns SQLite's last_row_id, or -1 if no row was inserted. */
    public long insert(String sql, Object... params) {
        D1Result result = run(sql, params);
        events.publishEvent(new D1WriteEvent());
        if (changes(result) == 0) {
            return -1L;
        }
        Object lastRowId = result.meta().get("last_row_id");
        return lastRowId instanceof Number n ? n.longValue() : -1L;
    }

    /**
     * Runs several statements in ONE request to Cloudflare. D1 runs a batch as a single
     * transaction: if any statement fails, none of them is applied.
     */
    public List<D1Result> batch(List<Statement> statements) {
        if (statements == null || statements.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> batch = new ArrayList<>();
        for (Statement statement : statements) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("sql", statement.sql());
            item.put("params", normalizeParams(statement.params()));
            batch.add(item);
        }
        List<D1Result> results = send(Map.of("batch", batch), statements.size() + " batched statements");
        events.publishEvent(new D1WriteEvent());
        return results;
    }

    /** Rows changed by an INSERT/UPDATE/DELETE result. */
    public static int changes(D1Result result) {
        Object changes = result.meta() == null ? null : result.meta().get("changes");
        return changes instanceof Number n ? n.intValue() : 0;
    }

    /** One SQL statement with its parameters, for {@link #batch(List)}. */
    public record Statement(String sql, Object... params) {
    }

    private D1Result run(String sql, Object... params) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sql", sql);
        body.put("params", normalizeParams(params));
        return send(body, sql).get(0);
    }

    private List<D1Result> send(Map<String, Object> body, String sql) {
        D1Response response;
        try {
            response = restClient.post()
                    .uri("/accounts/{accountId}/d1/database/{databaseId}/query", accountId, databaseId)
                    .body(body)
                    .retrieve()
                    .body(D1Response.class);
        } catch (RestClientResponseException e) {
            throw new RuntimeException("Cloudflare D1 HTTP " + e.getStatusCode().value() + " for SQL [" + sql
                    + "]: " + e.getResponseBodyAsString(), e);
        }

        if (response == null) {
            throw new RuntimeException("Empty response from Cloudflare D1");
        }
        if (!response.success() || response.result() == null || response.result().isEmpty()) {
            throw new RuntimeException("Cloudflare D1 request failed for SQL [" + sql + "]: " + response.errors());
        }
        for (D1Result result : response.result()) {
            if (!result.success()) {
                throw new RuntimeException("Cloudflare D1 query failed: " + sql);
            }
        }
        return response.result();
    }

    private static List<Object> normalizeParams(Object[] params) {
        List<Object> normalized = new ArrayList<>();
        if (params != null) {
            for (Object param : params) {
                if (param instanceof Boolean b) {
                    normalized.add(b ? 1 : 0);
                } else if (param instanceof java.time.LocalDateTime dt) {
                    normalized.add(D1Utils.formatDateTime(dt));
                } else if (param instanceof Enum<?> e) {
                    normalized.add(e.name());
                } else {
                    normalized.add(param);
                }
            }
        }
        return normalized;
    }

    public record D1Result(boolean success, List<Map<String, Object>> results, Map<String, Object> meta) {
    }

    public record D1Response(boolean success, List<D1Result> result, List<Map<String, Object>> errors) {
    }
}
