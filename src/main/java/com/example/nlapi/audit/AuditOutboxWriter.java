package com.example.nlapi.audit;

import com.example.nlapi.persistence.AuditOutboxEventEntity;
import com.example.nlapi.persistence.AuditOutboxEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Writes immutable, redacted audit events into audit_outbox_events within the governing DB transaction.
 */
@Component
public class AuditOutboxWriter {

    private final AuditOutboxEventRepository repository;
    private final ObjectMapper objectMapper;

    public AuditOutboxWriter(AuditOutboxEventRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    public void record(String requestId,
                       String tenantId,
                       String principalId,
                       String eventType,
                       String decisionCode,
                       Map<String, Object> redactedDetails) {
        AuditOutboxEventEntity event = new AuditOutboxEventEntity();
        event.setEventId(UUID.randomUUID().toString());
        event.setRequestId(requestId);
        event.setTenantId(tenantId);
        event.setPrincipalId(principalId);
        event.setEventType(eventType);
        event.setDecisionCode(decisionCode);
        event.setRedactedPayload(serialize(redactedDetails));
        event.setCreatedAt(OffsetDateTime.now());
        repository.save(event);
    }

    private String serialize(Map<String, Object> details) {
        try {
            return objectMapper.writeValueAsString(details != null ? details : Map.of());
        } catch (Exception e) {
            return "{}";
        }
    }
}
