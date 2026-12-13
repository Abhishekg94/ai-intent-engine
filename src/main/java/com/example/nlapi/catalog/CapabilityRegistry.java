package com.example.nlapi.catalog;

import com.example.nlapi.persistence.CapabilityVersionEntity;
import com.example.nlapi.persistence.CapabilityVersionId;
import com.example.nlapi.persistence.CapabilityVersionRepository;
import com.example.nlapi.persistence.RuntimeStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CapabilityRegistry {

    private static final Logger log = LoggerFactory.getLogger(CapabilityRegistry.class);
    private static final String ALL_CACHE_KEY = "ALL_CAPABILITIES";

    private final CapabilityVersionRepository repository;
    private final ObjectMapper objectMapper;
    private final Cache<String, List<CapabilityDescriptor>> cache;

    public CapabilityRegistry(CapabilityVersionRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(30))
                .maximumSize(10)
                .build();
    }

    public List<CapabilityDescriptor> listAll() {
        return cache.get(ALL_CACHE_KEY, k -> loadFromDb());
    }

    public List<CapabilityDescriptor> listActive() {
        return listAll().stream()
                .filter(c -> c.runtimeStatus() == RuntimeStatus.ACTIVE)
                .toList();
    }

    public Optional<CapabilityDescriptor> findByIdAndVersion(String capabilityId, String version) {
        return listAll().stream()
                .filter(c -> c.id().equals(capabilityId) && c.version().equals(version))
                .findFirst();
    }

    public Optional<CapabilityDescriptor> findLatestActive(String capabilityId) {
        return listActive().stream()
                .filter(c -> c.id().equals(capabilityId))
                .max(Comparator.comparing(CapabilityDescriptor::version));
    }

    @Transactional
    public CapabilityDescriptor updateRuntimeStatus(String capabilityId, String version, RuntimeStatus newStatus, String actor) {
        CapabilityVersionId id = new CapabilityVersionId(capabilityId, version);
        CapabilityVersionEntity entity = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Capability not found: " + capabilityId + "@" + version));
        entity.setRuntimeStatus(newStatus);
        entity.setUpdatedAt(OffsetDateTime.now());
        entity.setUpdatedBy(actor);
        repository.save(entity);
        evictCache();
        log.info("Updated capability runtimeStatus: {}@{} -> {} by {}", capabilityId, version, newStatus, actor);
        return toDescriptor(entity);
    }

    public void evictCache() {
        cache.invalidateAll();
    }

    private List<CapabilityDescriptor> loadFromDb() {
        return repository.findAll().stream()
                .map(this::toDescriptor)
                .sorted(Comparator.comparing(CapabilityDescriptor::id).thenComparing(CapabilityDescriptor::version))
                .toList();
    }

    private CapabilityDescriptor toDescriptor(CapabilityVersionEntity entity) {
        try {
            CapabilityDescriptor stored = objectMapper.readValue(entity.getDescriptorJson(), CapabilityDescriptor.class);
            return new CapabilityDescriptor(
                    entity.getId().getCapabilityId(),
                    entity.getId().getVersion(),
                    entity.getDomain(),
                    entity.getOwnerEmail(),
                    entity.getRiskLevel(),
                    entity.getExecutionMode(),
                    entity.getRuntimeStatus(),
                    stored.idempotencyRequired(),
                    stored.confirmationMode(),
                    stored.confirmationTtlSeconds(),
                    stored.requiredScopes() != null ? stored.requiredScopes() : List.of(),
                    entity.getAdapterKey(),
                    stored.schemaRef(),
                    stored.autoProceedThreshold(),
                    stored.clarifyThreshold(),
                    stored.description(),
                    stored.examples() != null ? stored.examples() : List.of(),
                    entity.getInputSchemaJson(),
                    entity.getSchemaChecksum()
            );
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize descriptor for " + entity.getId().getCapabilityId(), e);
        }
    }
}
