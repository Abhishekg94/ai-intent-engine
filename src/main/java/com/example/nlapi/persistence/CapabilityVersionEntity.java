package com.example.nlapi.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "capability_versions")
public class CapabilityVersionEntity {

    @EmbeddedId
    private CapabilityVersionId id;

    @Column(name = "domain", length = 64, nullable = false)
    private String domain;

    @Column(name = "owner_email", length = 255, nullable = false)
    private String ownerEmail;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", length = 16, nullable = false)
    private RiskLevel riskLevel;

    @Enumerated(EnumType.STRING)
    @Column(name = "execution_mode", length = 16, nullable = false)
    private ExecutionMode executionMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "runtime_status", length = 16, nullable = false)
    private RuntimeStatus runtimeStatus;

    @Column(name = "adapter_key", length = 120, nullable = false)
    private String adapterKey;

    @Column(name = "descriptor_json", columnDefinition = "TEXT", nullable = false)
    private String descriptorJson;

    @Column(name = "input_schema_json", columnDefinition = "TEXT", nullable = false)
    private String inputSchemaJson;

    @Column(name = "schema_checksum", length = 64, nullable = false)
    private String schemaChecksum;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "updated_by", length = 128, nullable = false)
    private String updatedBy;

    public CapabilityVersionId getId() { return id; }
    public void setId(CapabilityVersionId id) { this.id = id; }
    public String getDomain() { return domain; }
    public void setDomain(String domain) { this.domain = domain; }
    public String getOwnerEmail() { return ownerEmail; }
    public void setOwnerEmail(String ownerEmail) { this.ownerEmail = ownerEmail; }
    public RiskLevel getRiskLevel() { return riskLevel; }
    public void setRiskLevel(RiskLevel riskLevel) { this.riskLevel = riskLevel; }
    public ExecutionMode getExecutionMode() { return executionMode; }
    public void setExecutionMode(ExecutionMode executionMode) { this.executionMode = executionMode; }
    public RuntimeStatus getRuntimeStatus() { return runtimeStatus; }
    public void setRuntimeStatus(RuntimeStatus runtimeStatus) { this.runtimeStatus = runtimeStatus; }
    public String getAdapterKey() { return adapterKey; }
    public void setAdapterKey(String adapterKey) { this.adapterKey = adapterKey; }
    public String getDescriptorJson() { return descriptorJson; }
    public void setDescriptorJson(String descriptorJson) { this.descriptorJson = descriptorJson; }
    public String getInputSchemaJson() { return inputSchemaJson; }
    public void setInputSchemaJson(String inputSchemaJson) { this.inputSchemaJson = inputSchemaJson; }
    public String getSchemaChecksum() { return schemaChecksum; }
    public void setSchemaChecksum(String schemaChecksum) { this.schemaChecksum = schemaChecksum; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }
    public String getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(String updatedBy) { this.updatedBy = updatedBy; }
}
