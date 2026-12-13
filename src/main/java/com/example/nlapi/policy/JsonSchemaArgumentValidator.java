package com.example.nlapi.policy;

import com.example.nlapi.catalog.CapabilityDescriptor;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class JsonSchemaArgumentValidator {

    private final ObjectMapper objectMapper;
    private final JsonSchemaFactory schemaFactory;
    private final Cache<String, JsonSchema> schemaCache;

    public JsonSchemaArgumentValidator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.schemaFactory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
        this.schemaCache = Caffeine.newBuilder().maximumSize(500).build();
    }

    public List<FieldViolation> validate(CapabilityDescriptor capability, Map<String, Object> arguments) {
        String cacheKey = capability.key() + ":" + capability.schemaChecksum();
        JsonSchema schema = schemaCache.get(cacheKey, k -> schemaFactory.getSchema(capability.inputSchemaJson()));
        JsonNode node = objectMapper.valueToTree(arguments != null ? arguments : Map.of());
        Set<ValidationMessage> messages = schema.validate(node);
        return messages.stream()
                .map(m -> new FieldViolation(
                        cleanPath(m.getInstanceLocation() != null ? m.getInstanceLocation().toString() : "$"),
                        m.getType() != null ? m.getType().toUpperCase() : "SCHEMA_VIOLATION",
                        m.getMessage()
                ))
                .toList();
    }

    private static String cleanPath(String loc) {
        if (loc == null || loc.isBlank() || "$".equals(loc)) return "$";
        return loc.startsWith("$.") ? loc.substring(2) : loc;
    }
}
