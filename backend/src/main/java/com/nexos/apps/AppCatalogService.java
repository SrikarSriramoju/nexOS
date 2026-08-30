package com.nexos.apps;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fetches and caches the remote app catalog. On startup (or cache miss after TTL)
 * it fetches the registry's index.json. Falls back to the bundled catalog bundled
 * in the classpath if the remote is unreachable or the env var is not set.
 *
 * <p>Catalog entries are immutable cache reads — they are not written back to disk.
 */
@Service
public class AppCatalogService {

    private static final Logger log = LoggerFactory.getLogger(AppCatalogService.class);

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final String registryUrl;

    // In-memory cache — refreshed on TTL expiry
    private volatile List<CatalogEntry> cachedCatalog = null;
    private volatile Map<String, AppDefinition> cachedDefinitions = null;
    private volatile long cacheExpiry = 0L;
    private static final long TTL_MS = Duration.ofHours(1).toMillis();

    public AppCatalogService(
            ObjectMapper objectMapper,
            @Value("${nexos.registry.url:}") String registryUrl
    ) {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newHttpClient();
        this.registryUrl = registryUrl;
    }

    @PostConstruct
    void init() {
        // Warm the cache on startup
        refresh();
    }

    /**
     * Returns the full catalog. Uses cached value if TTL has not expired,
     * otherwise refreshes from the remote (or falls back to bundled).
     */
    public synchronized List<CatalogEntry> getCatalog() {
        if (cachedCatalog == null || System.currentTimeMillis() > cacheExpiry) {
            refresh();
        }
        return cachedCatalog != null ? cachedCatalog : Collections.emptyList();
    }

    /**
     * Returns a single catalog entry by id, or empty if not found.
     */
    public Optional<CatalogEntry> getCatalogEntry(String id) {
        return getCatalog().stream()
                .filter(e -> e.id().equals(id))
                .findFirst();
    }

    /**
     * Returns the deployment definition for an app. Cached alongside the catalog.
     */
    public Optional<AppDefinition> getAppDefinition(String id) {
        if (cachedDefinitions == null || System.currentTimeMillis() > cacheExpiry) {
            refresh();
        }
        return Optional.ofNullable(cachedDefinitions.get(id));
    }

    /**
     * Forces a cache refresh.
     */
    public synchronized void refresh() {
        if (registryUrl != null && !registryUrl.isBlank()) {
            tryFetchRemote();
        } else {
            loadBundled();
        }
        cacheExpiry = System.currentTimeMillis() + TTL_MS;
    }

    private void tryFetchRemote() {
        try {
            String url = registryUrl.endsWith("/") ? registryUrl + "index.json" : registryUrl + "/index.json";
            log.info("[AppCatalog] Fetching remote catalog from {}", url);
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                parseAndCache(response.body());
                log.info("[AppCatalog] Remote catalog loaded: {} apps", cachedCatalog.size());
            } else {
                log.warn("[AppCatalog] Remote catalog returned HTTP {} — falling back to bundled", response.statusCode());
                loadBundled();
            }
        } catch (Exception e) {
            log.warn("[AppCatalog] Failed to fetch remote catalog: {} — falling back to bundled", e.getMessage());
            loadBundled();
        }
    }

    private void loadBundled() {
        try {
            var is = getClass().getResourceAsStream("/apps-catalog.json");
            if (is == null) {
                log.error("[AppCatalog] No bundled catalog found at /apps-catalog.json");
                cachedCatalog = Collections.emptyList();
                cachedDefinitions = Collections.emptyMap();
                return;
            }
            String json = new String(is.readAllBytes());
            parseAndCache(json);
            log.info("[AppCatalog] Bundled catalog loaded: {} apps", cachedCatalog.size());
        } catch (Exception e) {
            log.error("[AppCatalog] Failed to load bundled catalog: {}", e.getMessage());
            cachedCatalog = Collections.emptyList();
            cachedDefinitions = Collections.emptyMap();
        }
    }

    private void parseAndCache(String json) throws java.io.IOException {
        // index.json is an array of CatalogEntry objects
        cachedCatalog = objectMapper.readValue(json, new TypeReference<>() {});

        // Also load bundled definitions
        cachedDefinitions = new ConcurrentHashMap<>();
        for (CatalogEntry entry : cachedCatalog) {
            try {
                var defIs = getClass().getResourceAsStream("/apps/" + entry.id() + ".json");
                if (defIs != null) {
                    AppDefinition def = objectMapper.readValue(defIs, AppDefinition.class);
                    cachedDefinitions.put(entry.id(), def);
                }
            } catch (Exception e) {
                log.warn("[AppCatalog] Could not load definition for {}: {}", entry.id(), e.getMessage());
            }
        }
    }
}
