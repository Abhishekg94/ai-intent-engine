package com.example.nlapi.execution;

public record ExecutionContext(
        String requestId,
        String tenantId,
        String principalId,
        String correlationId,
        String downstreamIdempotencyKey
) {}
