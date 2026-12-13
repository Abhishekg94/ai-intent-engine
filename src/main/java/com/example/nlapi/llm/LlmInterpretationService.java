package com.example.nlapi.llm;

import com.example.nlapi.config.NlApiProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Coordinates LLM invocation with Resilience4j fault tolerance, strict envelope JSON Schema Draft 2020-12
 * validation, and at most 1 bounded repair retry (fail-closed on persistent invalid output).
 */
@Service
public class LlmInterpretationService {

    private static final Logger log = LoggerFactory.getLogger(LlmInterpretationService.class);

    private final Map<String, LlmProvider> providers;
    private final PromptRegistry promptRegistry;
    private final NlApiProperties properties;
    private final ObjectMapper objectMapper;
    private final JsonSchema envelopeSchema;

    public LlmInterpretationService(List<LlmProvider> providerList,
                                    PromptRegistry promptRegistry,
                                    NlApiProperties properties,
                                    ObjectMapper objectMapper) {
        this.providers = providerList.stream()
                .collect(java.util.stream.Collectors.toMap(LlmProvider::providerId, p -> p));
        this.promptRegistry = promptRegistry;
        this.properties = properties;
        this.objectMapper = objectMapper;
        JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
        this.envelopeSchema = factory.getSchema(promptRegistry.envelopeSchemaJson());
    }

    @CircuitBreaker(name = "llmProvider")
    @Bulkhead(name = "llmProvider")
    @Retry(name = "llmTransient")
    public InterpretedPlanResult interpret(String correlationId,
                                           String systemPrompt,
                                           String userPayload) {
        LlmProvider provider = resolveProvider();
        int maxRepairs = Math.max(0, properties.llm().maxRepairRetries());
        String currentPayload = userPayload;
        int totalPromptTokens = 0;
        int totalCompletionTokens = 0;
        long totalLatencyMs = 0;

        for (int attempt = 0; attempt <= maxRepairs; attempt++) {
            LlmInterpretationRequest req = new LlmInterpretationRequest(
                    correlationId,
                    properties.llm().modelId(),
                    promptRegistry.promptVersion(),
                    promptRegistry.promptChecksum(),
                    systemPrompt,
                    currentPayload,
                    promptRegistry.envelopeSchemaJson(),
                    properties.llm().maxInputTokens(),
                    properties.llm().maxOutputTokens(),
                    properties.llm().temperature(),
                    properties.llm().timeout()
            );

            LlmInterpretationResponse resp = provider.interpret(req);
            totalPromptTokens += resp.promptTokens();
            totalCompletionTokens += resp.completionTokens();
            totalLatencyMs += resp.latencyMs();

            if (resp.finishReason() == FinishReason.CONTENT_FILTER) {
                throw new LlmStructuredOutputException("LLM output blocked by provider content filter.");
            }

            List<String> errors = validateEnvelope(resp.rawJson());
            if (errors.isEmpty()) {
                LlmPlanProposal proposal = parseProposal(resp.rawJson());
                return new InterpretedPlanResult(
                        proposal,
                        resp.providerId(),
                        resp.modelId(),
                        promptRegistry.promptVersion(),
                        promptRegistry.promptChecksum(),
                        totalPromptTokens,
                        totalCompletionTokens,
                        totalLatencyMs,
                        attempt > 0
                );
            }

            log.warn("LLM structured output failed envelope validation (attempt {}/{}): {}", attempt + 1, maxRepairs + 1, errors);
            if (attempt < maxRepairs) {
                currentPayload = promptRegistry.buildRepairPayload(userPayload, resp.rawJson(), errors);
            } else {
                throw new LlmStructuredOutputException("LLM output failed strict envelope validation after repair attempts: " + errors);
            }
        }
        throw new LlmStructuredOutputException("Unexpected fallthrough in LLM interpretation.");
    }

    private LlmProvider resolveProvider() {
        String configured = properties.llm().provider();
        LlmProvider provider = providers.get(configured);
        if (provider == null) {
            throw new LlmNonRetryableException("Unknown configured LLM provider: " + configured);
        }
        return provider;
    }

    private List<String> validateEnvelope(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return List.of("Response body is empty");
        }
        try {
            JsonNode node = objectMapper.readTree(rawJson);
            Set<ValidationMessage> violations = envelopeSchema.validate(node);
            return violations.stream().map(ValidationMessage::getMessage).toList();
        } catch (Exception e) {
            return List.of("Malformed JSON syntax: " + e.getMessage());
        }
    }

    private LlmPlanProposal parseProposal(String rawJson) {
        try {
            return objectMapper.readValue(rawJson, LlmPlanProposal.class);
        } catch (Exception e) {
            throw new LlmStructuredOutputException("Failed to deserialize validated LlmPlanProposal", e);
        }
    }

    public record InterpretedPlanResult(
            LlmPlanProposal proposal,
            String providerId,
            String modelId,
            String promptVersion,
            String promptChecksum,
            int promptTokens,
            int completionTokens,
            long latencyMs,
            boolean repaired
    ) {}
}
