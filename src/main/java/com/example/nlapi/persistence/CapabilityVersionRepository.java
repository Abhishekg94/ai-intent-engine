package com.example.nlapi.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CapabilityVersionRepository extends JpaRepository<CapabilityVersionEntity, CapabilityVersionId> {
    List<CapabilityVersionEntity> findByRuntimeStatus(RuntimeStatus runtimeStatus);
}
