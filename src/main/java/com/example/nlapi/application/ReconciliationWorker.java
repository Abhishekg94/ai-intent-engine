package com.example.nlapi.application;

import com.example.nlapi.api.dto.NlRequestResponse;
import com.example.nlapi.audit.AuditOutboxWriter;
import com.example.nlapi.execution.AdapterRegistry;
import com.example.nlapi.execution.CapabilityAdapter;
import com.example.nlapi.execution.ExecutionContext;
import com.example.nlapi.persistence.ExecutionOutcome;
import com.example.nlapi.persistence.ExecutionRecordEntity;
import com.example.nlapi.persistence.ExecutionRecordRepository;
import com.example.nlapi.persistence.NlRequestEntity;
import com.example.nlapi.persistence.NlRequestRepository;
import com.example.nlapi.persistence.RequestStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class ReconciliationWorker {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationWorker.class);
    private static final int MAX_ATTEMPTS = 5;

    private final ExecutionRecordRepository executionRepository;
    private final NlRequestRepository requestRepository;
    private final AdapterRegistry adapterRegistry;
    private final RequestStateMachine stateMachine;
    private final AuditOutboxWriter auditWriter;
    private final TransactionTemplate txTemplate;
    private final ObjectMapper objectMapper;

    public ReconciliationWorker(ExecutionRecordRepository executionRepository,
                                NlRequestRepository requestRepository,
                                AdapterRegistry adapterRegistry,
                                RequestStateMachine stateMachine,
                                AuditOutboxWriter auditWriter,
                                TransactionTemplate txTemplate,
                                ObjectMapper objectMapper) {
        this.executionRepository = executionRepository;
        this.requestRepository = requestRepository;
        this.adapterRegistry = adapterRegistry;
        this.stateMachine = stateMachine;
        this.auditWriter = auditWriter;
        this.txTemplate = txTemplate;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelayString = "15000")
    public int reconcilePendingExecutions() {
        List<ExecutionRecordEntity> due = executionRepository
                .findByOutcomeAndNextReconcileAtLessThanEqual(ExecutionOutcome.UNKNOWN, OffsetDateTime.now());
        int resolved = 0;
        for (ExecutionRecordEntity exec : due) {
            if (reconcileOne(exec.getRequestId())) {
                resolved++;
            }
        }
        return resolved;
    }

    public boolean reconcileOne(String requestId) {
        ExecutionRecordEntity exec = executionRepository.findByRequestId(requestId).orElse(null);
        NlRequestEntity req = requestRepository.findById(requestId).orElse(null);
        if (exec == null || req == null || exec.getOutcome() != ExecutionOutcome.UNKNOWN) {
            return false;
        }
        CapabilityAdapter adapter = adapterRegistry.find(exec.getAdapterKey()).orElse(null);
        if (adapter == null) {
            return false;
        }

        ExecutionContext ctx = new ExecutionContext(
                req.getRequestId(), req.getTenantId(), req.getPrincipalId(),
                req.getCorrelationId(), exec.getDownstreamIdempotencyKey()
        );
        CapabilityAdapter.ReconciliationResult result = adapter.reconcile(ctx);

        return Boolean.TRUE.equals(txTemplate.execute(status -> {
            ExecutionRecordEntity freshExec = executionRepository.findByRequestId(requestId).orElseThrow();
            NlRequestEntity freshReq = requestRepository.findById(requestId).orElseThrow();
            if (freshExec.getOutcome() != ExecutionOutcome.UNKNOWN) {
                return false;
            }
            OffsetDateTime now = OffsetDateTime.now();

            switch (result.state()) {
                case SUCCEEDED -> {
                    freshExec.setOutcome(ExecutionOutcome.SUCCEEDED);
                    freshExec.setDownstreamReference(result.downstreamReference());
                    freshExec.setCompletedAt(now);
                    freshExec.setNextReconcileAt(null);
                    freshReq.setStatus(stateMachine.transition(freshReq.getStatus(), RequestStatus.SUCCEEDED));
                    freshReq.setErrorCode(null);
                    freshReq.setUpdatedAt(now);
                    NlRequestResponse envelope = new NlRequestResponse(
                            freshReq.getRequestId(), RequestStatus.SUCCEEDED.name(),
                            new NlRequestResponse.IntentSummary(freshReq.getCapabilityId(), freshReq.getCapabilityVersion(), "Reconciled execution"),
                            result.payload(), null, freshReq.getTurnCount(), freshReq.getMaxTurns(),
                            freshReq.getCorrelationId(), now
                    );
                    freshReq.setResponseEnvelope(serialize(envelope));
                    executionRepository.save(freshExec);
                    requestRepository.save(freshReq);
                    auditWriter.record(requestId, freshReq.getTenantId(), freshReq.getPrincipalId(),
                            "RECONCILIATION_SUCCEEDED", "SUCCEEDED",
                            Map.of("downstreamReference", String.valueOf(result.downstreamReference())));
                    log.info("Reconciled requestId={} -> SUCCEEDED (ref={})", requestId, result.downstreamReference());
                    return true;
                }
                case NOT_APPLIED -> {
                    freshExec.setOutcome(ExecutionOutcome.FAILED);
                    freshExec.setCompletedAt(now);
                    freshExec.setNextReconcileAt(null);
                    freshReq.setStatus(stateMachine.transition(freshReq.getStatus(), RequestStatus.FAILED));
                    freshReq.setErrorCode("NL-010");
                    freshReq.setUpdatedAt(now);
                    executionRepository.save(freshExec);
                    requestRepository.save(freshReq);
                    auditWriter.record(requestId, freshReq.getTenantId(), freshReq.getPrincipalId(),
                            "RECONCILIATION_NOT_APPLIED", "FAILED", Map.of());
                    return true;
                }
                case STILL_UNKNOWN, UNSUPPORTED -> {
                    short attempts = (short) (freshExec.getReconcileAttempts() + 1);
                    freshExec.setReconcileAttempts(attempts);
                    if (attempts >= MAX_ATTEMPTS) {
                        freshExec.setOutcome(ExecutionOutcome.MANUAL_REVIEW);
                        freshExec.setNextReconcileAt(null);
                        auditWriter.record(requestId, freshReq.getTenantId(), freshReq.getPrincipalId(),
                                "RECONCILIATION_MANUAL_REVIEW", "MANUAL_REVIEW", Map.of("attempts", attempts));
                    } else {
                        freshExec.setNextReconcileAt(now.plusSeconds((long) Math.pow(3, attempts) * 5L));
                    }
                    executionRepository.save(freshExec);
                    return false;
                }
            }
            return false;
        }));
    }

    private String serialize(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return null;
        }
    }
}
