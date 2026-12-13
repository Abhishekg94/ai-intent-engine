package com.example.nlapi.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "interpretation_turns")
public class InterpretationTurnEntity {

    @Id
    @Column(name = "turn_id", length = 36, nullable = false)
    private String turnId;

    @Column(name = "request_id", length = 36, nullable = false)
    private String requestId;

    @Column(name = "turn_number", nullable = false)
    private short turnNumber;

    @Column(name = "model_id", length = 100, nullable = false)
    private String modelId;

    @Column(name = "provider_id", length = 64, nullable = false)
    private String providerId;

    @Column(name = "prompt_version", length = 64, nullable = false)
    private String promptVersion;

    @Column(name = "prompt_checksum", length = 64, nullable = false)
    private String promptChecksum;

    @Column(name = "capability_id", length = 120)
    private String capabilityId;

    @Column(name = "capability_version", length = 20)
    private String capabilityVersion;

    @Column(name = "sanitized_arguments", columnDefinition = "TEXT")
    private String sanitizedArguments;

    @Column(name = "missing_fields", columnDefinition = "TEXT", nullable = false)
    private String missingFields = "[]";

    @Column(name = "ambiguities", columnDefinition = "TEXT", nullable = false)
    private String ambiguities = "[]";

    @Column(name = "confidence", precision = 4, scale = 3)
    private BigDecimal confidence;

    @Column(name = "prompt_tokens", nullable = false)
    private int promptTokens;

    @Column(name = "completion_tokens", nullable = false)
    private int completionTokens;

    @Column(name = "llm_latency_ms", nullable = false)
    private int llmLatencyMs;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    public String getTurnId() { return turnId; }
    public void setTurnId(String turnId) { this.turnId = turnId; }
    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public short getTurnNumber() { return turnNumber; }
    public void setTurnNumber(short turnNumber) { this.turnNumber = turnNumber; }
    public String getModelId() { return modelId; }
    public void setModelId(String modelId) { this.modelId = modelId; }
    public String getProviderId() { return providerId; }
    public void setProviderId(String providerId) { this.providerId = providerId; }
    public String getPromptVersion() { return promptVersion; }
    public void setPromptVersion(String promptVersion) { this.promptVersion = promptVersion; }
    public String getPromptChecksum() { return promptChecksum; }
    public void setPromptChecksum(String promptChecksum) { this.promptChecksum = promptChecksum; }
    public String getCapabilityId() { return capabilityId; }
    public void setCapabilityId(String capabilityId) { this.capabilityId = capabilityId; }
    public String getCapabilityVersion() { return capabilityVersion; }
    public void setCapabilityVersion(String capabilityVersion) { this.capabilityVersion = capabilityVersion; }
    public String getSanitizedArguments() { return sanitizedArguments; }
    public void setSanitizedArguments(String sanitizedArguments) { this.sanitizedArguments = sanitizedArguments; }
    public String getMissingFields() { return missingFields; }
    public void setMissingFields(String missingFields) { this.missingFields = missingFields; }
    public String getAmbiguities() { return ambiguities; }
    public void setAmbiguities(String ambiguities) { this.ambiguities = ambiguities; }
    public BigDecimal getConfidence() { return confidence; }
    public void setConfidence(BigDecimal confidence) { this.confidence = confidence; }
    public int getPromptTokens() { return promptTokens; }
    public void setPromptTokens(int promptTokens) { this.promptTokens = promptTokens; }
    public int getCompletionTokens() { return completionTokens; }
    public void setCompletionTokens(int completionTokens) { this.completionTokens = completionTokens; }
    public int getLlmLatencyMs() { return llmLatencyMs; }
    public void setLlmLatencyMs(int llmLatencyMs) { this.llmLatencyMs = llmLatencyMs; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
