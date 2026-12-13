package com.example.nlapi.persistence;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InterpretationTurnRepository extends JpaRepository<InterpretationTurnEntity, String> {
    List<InterpretationTurnEntity> findByRequestIdOrderByTurnNumberAsc(String requestId);
    Optional<InterpretationTurnEntity> findTopByRequestIdOrderByTurnNumberDesc(String requestId);
}
