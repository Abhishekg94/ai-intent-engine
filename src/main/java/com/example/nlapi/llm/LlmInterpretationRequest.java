package com.example.nlapi.llm;

import java.time.Duration;

public record LlmInterpretationRequest(
        String correlationId,
        String modelId,
        String promptVersion,
        String promptChecksum,
        String systemPrompt,
        String userPayload,
        String outputJsonSchema,
        int maxInputTokens,
        int maxOutputTokens,
        double temperature,
        Duration timeout
) {}
