package com.example.nlapi.api.dto;

import java.util.List;

public record CapabilitySummaryResponse(
        String id,
        String version,
        String domain,
        String riskLevel,
        String runtimeStatus,
        boolean idempotencyRequired,
        String confirmationMode,
        String description,
        List<String> requiredScopes
) {}
