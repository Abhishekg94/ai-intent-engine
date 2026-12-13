package com.example.nlapi.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.Objects;

@Embeddable
public class IdempotencyRecordId implements Serializable {

    @Column(name = "tenant_id", length = 64, nullable = false)
    private String tenantId;

    @Column(name = "idempotency_key_hash", length = 64, nullable = false)
    private String idempotencyKeyHash;

    public IdempotencyRecordId() {}

    public IdempotencyRecordId(String tenantId, String idempotencyKeyHash) {
        this.tenantId = tenantId;
        this.idempotencyKeyHash = idempotencyKeyHash;
    }

    public String getTenantId() { return tenantId; }
    public String getIdempotencyKeyHash() { return idempotencyKeyHash; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof IdempotencyRecordId that)) return false;
        return Objects.equals(tenantId, that.tenantId) && Objects.equals(idempotencyKeyHash, that.idempotencyKeyHash);
    }

    @Override
    public int hashCode() {
        return Objects.hash(tenantId, idempotencyKeyHash);
    }
}
