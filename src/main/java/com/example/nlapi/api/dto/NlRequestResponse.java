package com.example.nlapi.api.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

public record NlRequestResponse(
        String requestId,
        String status,
        IntentSummary intent,
        Object result,
        NextAction nextAction,
        int turnCount,
        int maxTurns,
        String correlationId,
        OffsetDateTime timestamp
) {
    public record IntentSummary(
            String capability,
            String capabilityVersion,
            String summary
    ) {}

    public record NextAction(
            String type,                      // CLARIFICATION | CONFIRM
            String question,
            List<String> requiredFields,
            List<String> options,
            String confirmationToken,
            Map<String, Object> confirmationSummary,
            OffsetDateTime expiresAt
    ) {}
}
