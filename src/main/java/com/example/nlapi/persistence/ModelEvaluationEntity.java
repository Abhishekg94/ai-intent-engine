package com.example.nlapi.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

@Entity
@Table(name = "model_evaluations")
public class ModelEvaluationEntity {

    @Id
    @Column(name = "evaluation_id", length = 36, nullable = false)
    private String evaluationId;

    @Column(name = "dataset_version", length = 64, nullable = false)
    private String datasetVersion;

    @Column(name = "capability_id", length = 120, nullable = false)
    private String capabilityId;

    @Column(name = "model_id", length = 100, nullable = false)
    private String modelId;

    @Column(name = "prompt_version", length = 64, nullable = false)
    private String promptVersion;

    @Column(name = "metrics_json", columnDefinition = "TEXT", nullable = false)
    private String metricsJson;

    @Column(name = "passed_gate", nullable = false)
    private boolean passedGate;

    @Column(name = "run_at", nullable = false)
    private OffsetDateTime runAt;

    public String getEvaluationId() { return evaluationId; }
    public void setEvaluationId(String evaluationId) { this.evaluationId = evaluationId; }
    public String getDatasetVersion() { return datasetVersion; }
    public void setDatasetVersion(String datasetVersion) { this.datasetVersion = datasetVersion; }
    public String getCapabilityId() { return capabilityId; }
    public void setCapabilityId(String capabilityId) { this.capabilityId = capabilityId; }
    public String getModelId() { return modelId; }
    public void setModelId(String modelId) { this.modelId = modelId; }
    public String getPromptVersion() { return promptVersion; }
    public void setPromptVersion(String promptVersion) { this.promptVersion = promptVersion; }
    public String getMetricsJson() { return metricsJson; }
    public void setMetricsJson(String metricsJson) { this.metricsJson = metricsJson; }
    public boolean isPassedGate() { return passedGate; }
    public void setPassedGate(boolean passedGate) { this.passedGate = passedGate; }
    public OffsetDateTime getRunAt() { return runAt; }
    public void setRunAt(OffsetDateTime runAt) { this.runAt = runAt; }
}
