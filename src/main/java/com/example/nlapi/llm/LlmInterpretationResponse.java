package com.example.nlapi.llm;

public record LlmInterpretationResponse(
        String rawJson,
        String providerId,
        String modelId,
        String providerRequestId,
        int promptTokens,
        int completionTokens,
        long latencyMs,
        FinishReason finishReason
) {}
