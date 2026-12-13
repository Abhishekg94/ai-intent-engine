package com.example.nlapi.privacy;

import com.example.nlapi.config.NlApiProperties;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class InMemoryTokenVault implements TokenVault {

    private final Cache<String, Map<String, String>> store;

    public InMemoryTokenVault(NlApiProperties properties) {
        this.store = Caffeine.newBuilder()
                .expireAfterWrite(properties.privacy().piiVaultTtl())
                .maximumSize(50_000)
                .build();
    }

    @Override
    public void put(String requestId, String placeholder, String sensitiveValue) {
        Map<String, String> map = store.get(requestId, k -> new ConcurrentHashMap<>());
        map.put(placeholder, sensitiveValue);
    }

    @Override
    public Map<String, String> getAll(String requestId) {
        Map<String, String> map = store.getIfPresent(requestId);
        return map == null ? Map.of() : Map.copyOf(map);
    }

    @Override
    public void purge(String requestId) {
        store.invalidate(requestId);
    }
}
