package com.example.nlapi.persistence;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExecutionRecordRepository extends JpaRepository<ExecutionRecordEntity, String> {
    Optional<ExecutionRecordEntity> findByRequestId(String requestId);
    List<ExecutionRecordEntity> findByOutcomeAndNextReconcileAtLessThanEqual(ExecutionOutcome outcome, OffsetDateTime now);
    long countByOutcome(ExecutionOutcome outcome);
}
