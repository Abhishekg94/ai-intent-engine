package com.example.nlapi.catalog;

import com.example.nlapi.persistence.CapabilityVersionEntity;
import com.example.nlapi.persistence.CapabilityVersionId;
import com.example.nlapi.persistence.CapabilityVersionRepository;
import com.example.nlapi.persistence.ConfirmationMode;
import com.example.nlapi.persistence.ExecutionMode;
import com.example.nlapi.persistence.RiskLevel;
import com.example.nlapi.persistence.RuntimeStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class CatalogBootstrapLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CatalogBootstrapLoader.class);

    private final CapabilityVersionRepository repository;
    private final CapabilityRegistry registry;
    private final ObjectMapper jsonMapper;
    private final ObjectMapper yamlMapper;

    public CatalogBootstrapLoader(CapabilityVersionRepository repository,
                                  CapabilityRegistry registry,
                                  ObjectMapper jsonMapper) {
        this.repository = repository;
        this.registry = registry;
        this.jsonMapper = jsonMapper;
        this.yamlMapper = new ObjectMapper(new YAMLFactory());
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws Exception {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        Resource[] resources = resolver.getResources("classpath*:catalog/*.yml");
        int loaded = 0;
        for (Resource resource : resources) {
            YamlCapabilitySpec spec = yamlMapper.readValue(resource.getInputStream(), YamlCapabilitySpec.class);
            String schemaJson = loadSchema(spec.schemaRef());
            String checksum = sha256(schemaJson);

            CapabilityDescriptor descriptor = new CapabilityDescriptor(
                    spec.id(),
                    spec.version(),
                    spec.domain(),
                    spec.ownerEmail(),
                    spec.riskLevel(),
                    spec.executionMode(),
                    spec.runtimeStatus(),
                    spec.idempotencyRequired(),
                    spec.confirmationMode(),
                    spec.confirmationTtlSeconds(),
                    spec.requiredScopes() != null ? spec.requiredScopes() : List.of(),
                    spec.adapterKey(),
                    spec.schemaRef(),
                    spec.autoProceedThreshold(),
                    spec.clarifyThreshold(),
                    spec.description(),
                    spec.examples() != null ? spec.examples() : List.of(),
                    schemaJson,
                    checksum
            );

            CapabilityVersionId id = new CapabilityVersionId(descriptor.id(), descriptor.version());
            CapabilityVersionEntity existing = repository.findById(id).orElse(null);
            CapabilityVersionEntity entity = existing != null ? existing : new CapabilityVersionEntity();
            entity.setId(id);
            entity.setDomain(descriptor.domain());
            entity.setOwnerEmail(descriptor.ownerEmail());
            entity.setRiskLevel(descriptor.riskLevel());
            entity.setExecutionMode(descriptor.executionMode());
            // Preserve runtime kill-switch override if already persisted
            entity.setRuntimeStatus(existing != null ? existing.getRuntimeStatus() : descriptor.runtimeStatus());
            entity.setAdapterKey(descriptor.adapterKey());
            entity.setDescriptorJson(jsonMapper.writeValueAsString(descriptor));
            entity.setInputSchemaJson(schemaJson);
            entity.setSchemaChecksum(checksum);
            entity.setUpdatedAt(OffsetDateTime.now());
            entity.setUpdatedBy("bootstrap-loader");

            repository.save(entity);
            loaded++;
        }
        registry.evictCache();
        log.info("Loaded {} capability definitions into catalog registry.", loaded);
    }

    private String loadSchema(String schemaRef) throws IOException {
        ClassPathResource schemaResource = new ClassPathResource(schemaRef);
        return new String(schemaResource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static String sha256(String content) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    record YamlCapabilitySpec(
            String id,
            String version,
            String domain,
            String ownerEmail,
            RiskLevel riskLevel,
            ExecutionMode executionMode,
            RuntimeStatus runtimeStatus,
            boolean idempotencyRequired,
            ConfirmationMode confirmationMode,
            int confirmationTtlSeconds,
            List<String> requiredScopes,
            String adapterKey,
            String schemaRef,
            double autoProceedThreshold,
            double clarifyThreshold,
            String description,
            List<CapabilityDescriptor.CapabilityExample> examples
    ) {}
}
