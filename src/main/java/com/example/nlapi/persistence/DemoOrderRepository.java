package com.example.nlapi.persistence;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DemoOrderRepository extends JpaRepository<DemoOrderEntity, String> {
    List<DemoOrderEntity> findByTenantIdAndPrincipalIdOrderByCreatedAtDesc(String tenantId, String principalId);
    List<DemoOrderEntity> findByTenantIdAndPrincipalIdAndOrderStatusOrderByCreatedAtDesc(String tenantId, String principalId, String orderStatus);
    List<DemoOrderEntity> findByTenantIdAndPrincipalIdAndTotalAmountGreaterThanEqualOrderByCreatedAtDesc(String tenantId, String principalId, BigDecimal minAmount);
    Optional<DemoOrderEntity> findByOrderIdAndTenantIdAndPrincipalId(String orderId, String tenantId, String principalId);
    Optional<DemoOrderEntity> findByDownstreamIdempotencyKey(String downstreamIdempotencyKey);
}
