package com.example.nlapi.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "idempotency_records")
public class IdempotencyRecordEntity {

    @EmbeddedId
    private IdempotencyRecordId id;

    @Column(name = "request_payload_hash", length = 64, nullable = false)
    private String requestPayloadHash;

    @Column(name = "request_id", length = 36, nullable = false)
    private String requestId;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    public IdempotencyRecordId getId() { return id; }
    public void setId(IdempotencyRecordId id) { this.id = id; }
    public String getRequestPayloadHash() { return requestPayloadHash; }
    public void setRequestPayloadHash(String requestPayloadHash) { this.requestPayloadHash = requestPayloadHash; }
    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getExpiresAt() { return expiresAt; }
    public void setExpiresAt(OffsetDateTime expiresAt) { this.expiresAt = expiresAt; }
}
