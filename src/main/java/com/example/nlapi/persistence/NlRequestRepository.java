package com.example.nlapi.persistence;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NlRequestRepository extends JpaRepository<NlRequestEntity, String> {
    Optional<NlRequestEntity> findByRequestIdAndTenantIdAndPrincipalId(String requestId, String tenantId, String principalId);
}
