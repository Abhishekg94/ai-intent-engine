package com.example.nlapi.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.OffsetDateTime;

@Entity
@Table(name = "nl_requests")
public class NlRequestEntity {

    @Id
    @Column(name = "request_id", length = 36, nullable = false)
    private String requestId;

    @Column(name = "tenant_id", length = 64, nullable = false)
    private String tenantId;

    @Column(name = "principal_id", length = 128, nullable = false)
    private String principalId;

    @Column(name = "correlation_id", length = 64, nullable = false)
    private String correlationId;

    @Column(name = "locale", length = 16, nullable = false)
    private String locale = "en-US";

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false)
    private RequestStatus status;

    @Column(name = "capability_id", length = 120)
    private String capabilityId;

    @Column(name = "capability_version", length = 20)
    private String capabilityVersion;

    @Column(name = "intent_sha256", length = 64, nullable = false)
    private String intentSha256;

    @Column(name = "turn_count", nullable = false)
    private short turnCount = 0;

    @Column(name = "max_turns", nullable = false)
    private short maxTurns = 3;

    @Column(name = "expires_at")
    private OffsetDateTime expiresAt;

    @Column(name = "error_code", length = 32)
    private String errorCode;

    @Column(name = "response_envelope", columnDefinition = "TEXT")
    private String responseEnvelope;

    @Version
    @Column(name = "version", nullable = false)
    private long version = 0L;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }
    public String getPrincipalId() { return principalId; }
    public void setPrincipalId(String principalId) { this.principalId = principalId; }
    public String getCorrelationId() { return correlationId; }
    public void setCorrelationId(String correlationId) { this.correlationId = correlationId; }
    public String getLocale() { return locale; }
    public void setLocale(String locale) { this.locale = locale; }
    public RequestStatus getStatus() { return status; }
    public void setStatus(RequestStatus status) { this.status = status; }
    public String getCapabilityId() { return capabilityId; }
    public void setCapabilityId(String capabilityId) { this.capabilityId = capabilityId; }
    public String getCapabilityVersion() { return capabilityVersion; }
    public void setCapabilityVersion(String capabilityVersion) { this.capabilityVersion = capabilityVersion; }
    public String getIntentSha256() { return intentSha256; }
    public void setIntentSha256(String intentSha256) { this.intentSha256 = intentSha256; }
    public short getTurnCount() { return turnCount; }
    public void setTurnCount(short turnCount) { this.turnCount = turnCount; }
    public short getMaxTurns() { return maxTurns; }
    public void setMaxTurns(short maxTurns) { this.maxTurns = maxTurns; }
    public OffsetDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(OffsetDateTime expiresAt) { this.expiresAt = expiresAt; }
    public String getErrorCode() { return errorCode; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    public String getResponseEnvelope() { return responseEnvelope; }
    public void setResponseEnvelope(String responseEnvelope) { this.responseEnvelope = responseEnvelope; }
    public long getVersion() { return version; }
    public void setVersion(long version) { this.version = version; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
}
