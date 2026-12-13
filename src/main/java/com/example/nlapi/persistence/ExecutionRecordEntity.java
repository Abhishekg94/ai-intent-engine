package com.example.nlapi.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "execution_records")
public class ExecutionRecordEntity {

    @Id
    @Column(name = "execution_id", length = 36, nullable = false)
    private String executionId;

    @Column(name = "request_id", length = 36, nullable = false, unique = true)
    private String requestId;

    @Column(name = "tenant_id", length = 64, nullable = false)
    private String tenantId;

    @Column(name = "adapter_key", length = 120, nullable = false)
    private String adapterKey;

    @Column(name = "downstream_idempotency_key", length = 64, nullable = false, unique = true)
    private String downstreamIdempotencyKey;

    @Column(name = "downstream_reference", length = 255)
    private String downstreamReference;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", length = 32, nullable = false)
    private ExecutionOutcome outcome;

    @Column(name = "reconcile_attempts", nullable = false)
    private short reconcileAttempts = 0;

    @Column(name = "next_reconcile_at")
    private OffsetDateTime nextReconcileAt;

    @Column(name = "downstream_latency_ms")
    private Integer downstreamLatencyMs;

    @Column(name = "error_detail_code", length = 64)
    private String errorDetailCode;

    @Column(name = "started_at", nullable = false)
    private OffsetDateTime startedAt;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    public String getExecutionId() { return executionId; }
    public void setExecutionId(String executionId) { this.executionId = executionId; }
    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }
    public String getAdapterKey() { return adapterKey; }
    public void setAdapterKey(String adapterKey) { this.adapterKey = adapterKey; }
    public String getDownstreamIdempotencyKey() { return downstreamIdempotencyKey; }
    public void setDownstreamIdempotencyKey(String downstreamIdempotencyKey) { this.downstreamIdempotencyKey = downstreamIdempotencyKey; }
    public String getDownstreamReference() { return downstreamReference; }
    public void setDownstreamReference(String downstreamReference) { this.downstreamReference = downstreamReference; }
    public ExecutionOutcome getOutcome() { return outcome; }
    public void setOutcome(ExecutionOutcome outcome) { this.outcome = outcome; }
    public short getReconcileAttempts() { return reconcileAttempts; }
    public void setReconcileAttempts(short reconcileAttempts) { this.reconcileAttempts = reconcileAttempts; }
    public OffsetDateTime getNextReconcileAt() { return nextReconcileAt; }
    public void setNextReconcileAt(OffsetDateTime nextReconcileAt) { this.nextReconcileAt = nextReconcileAt; }
    public Integer getDownstreamLatencyMs() { return downstreamLatencyMs; }
    public void setDownstreamLatencyMs(Integer downstreamLatencyMs) { this.downstreamLatencyMs = downstreamLatencyMs; }
    public String getErrorDetailCode() { return errorDetailCode; }
    public void setErrorDetailCode(String errorDetailCode) { this.errorDetailCode = errorDetailCode; }
    public OffsetDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(OffsetDateTime startedAt) { this.startedAt = startedAt; }
    public OffsetDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(OffsetDateTime completedAt) { this.completedAt = completedAt; }
}
