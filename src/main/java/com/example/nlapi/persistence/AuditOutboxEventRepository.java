package com.example.nlapi.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditOutboxEventRepository extends JpaRepository<AuditOutboxEventEntity, String> {
    List<AuditOutboxEventEntity> findByRequestIdOrderByCreatedAtAsc(String requestId);
    List<AuditOutboxEventEntity> findTop100ByPublishedAtIsNullOrderByCreatedAtAsc();
}
