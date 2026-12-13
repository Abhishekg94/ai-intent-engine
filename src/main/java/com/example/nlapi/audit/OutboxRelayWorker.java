package com.example.nlapi.audit;

import com.example.nlapi.persistence.AuditOutboxEventEntity;
import com.example.nlapi.persistence.AuditOutboxEventRepository;
import java.time.OffsetDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class OutboxRelayWorker {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayWorker.class);

    private final AuditOutboxEventRepository repository;

    public OutboxRelayWorker(AuditOutboxEventRepository repository) {
        this.repository = repository;
    }

    @Scheduled(fixedDelayString = "10000")
    @Transactional
    public int relayPendingEvents() {
        List<AuditOutboxEventEntity> pending = repository.findTop100ByPublishedAtIsNullOrderByCreatedAtAsc();
        if (pending.isEmpty()) {
            return 0;
        }
        OffsetDateTime now = OffsetDateTime.now();
        for (AuditOutboxEventEntity event : pending) {
            // In production, publish to SIEM / Kafka / WORM storage before stamping publishedAt
            log.info("AUDIT_OUTBOX eventId={} requestId={} tenant={} eventType={} decision={}",
                    event.getEventId(), event.getRequestId(), event.getTenantId(),
                    event.getEventType(), event.getDecisionCode());
            event.setPublishedAt(now);
        }
        repository.saveAll(pending);
        return pending.size();
    }
}
