package com.example.nlapi.catalog;

import com.example.nlapi.persistence.ConfirmationMode;
import com.example.nlapi.persistence.ExecutionMode;
import com.example.nlapi.persistence.RiskLevel;
import com.example.nlapi.persistence.RuntimeStatus;
import java.util.List;
import java.util.Map;

public record CapabilityDescriptor(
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
        List<CapabilityExample> examples,
        String inputSchemaJson,
        String schemaChecksum
) {
    public record CapabilityExample(
            String intent,
            Map<String, Object> arguments
    ) {}

    public String key() {
        return id + "@" + version;
    }

    public CapabilityDescriptor withRuntimeStatus(RuntimeStatus newStatus) {
        return new CapabilityDescriptor(
                id, version, domain, ownerEmail, riskLevel, executionMode, newStatus,
                idempotencyRequired, confirmationMode, confirmationTtlSeconds, requiredScopes,
                adapterKey, schemaRef, autoProceedThreshold, clarifyThreshold, description,
                examples, inputSchemaJson, schemaChecksum
        );
    }
}
