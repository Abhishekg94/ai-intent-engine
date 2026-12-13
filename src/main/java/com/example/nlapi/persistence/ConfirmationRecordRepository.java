package com.example.nlapi.persistence;

import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ConfirmationRecordRepository extends JpaRepository<ConfirmationRecordEntity, String> {

    Optional<ConfirmationRecordEntity> findByRequestIdAndTokenHashAndTenantIdAndPrincipalId(
            String requestId, String tokenHash, String tenantId, String principalId);

    Optional<ConfirmationRecordEntity> findTopByRequestIdOrderByCreatedAtDesc(String requestId);

    @Modifying
    @Query("""
            UPDATE ConfirmationRecordEntity c
               SET c.consumedAt = :now
             WHERE c.requestId = :requestId
               AND c.tokenHash = :tokenHash
               AND c.tenantId = :tenantId
               AND c.principalId = :principalId
               AND c.consumedAt IS NULL
               AND c.expiresAt > :now
            """)
    int consumeAtomically(@Param("requestId") String requestId,
                          @Param("tokenHash") String tokenHash,
                          @Param("tenantId") String tenantId,
                          @Param("principalId") String principalId,
                          @Param("now") OffsetDateTime now);
}
