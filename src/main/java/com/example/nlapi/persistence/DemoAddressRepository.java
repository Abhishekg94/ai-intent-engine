package com.example.nlapi.persistence;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DemoAddressRepository extends JpaRepository<DemoAddressEntity, String> {
    List<DemoAddressEntity> findByTenantIdAndPrincipalId(String tenantId, String principalId);
    Optional<DemoAddressEntity> findByAddressIdAndTenantIdAndPrincipalId(String addressId, String tenantId, String principalId);
    Optional<DemoAddressEntity> findFirstByTenantIdAndPrincipalIdAndIsDefaultTrue(String tenantId, String principalId);
}
