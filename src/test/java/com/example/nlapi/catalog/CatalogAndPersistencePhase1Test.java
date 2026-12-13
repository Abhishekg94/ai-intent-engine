package com.example.nlapi.catalog;

import com.example.nlapi.persistence.DemoOrderRepository;
import com.example.nlapi.persistence.DemoProductRepository;
import com.example.nlapi.persistence.RuntimeStatus;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class CatalogAndPersistencePhase1Test {

    @Autowired
    private CapabilityRegistry registry;

    @Autowired
    private CapabilitySelector selector;

    @Autowired
    private DemoProductRepository productRepository;

    @Autowired
    private DemoOrderRepository orderRepository;

    @Test
    void shouldLoadAllFourGeneralUseCaseIntentsIntoH2AndCache() {
        List<CapabilityDescriptor> active = registry.listActive();
        assertThat(active)
                .extracting(CapabilityDescriptor::id)
                .containsExactlyInAnyOrder("orders.search", "orders.get_status", "tickets.create", "orders.create");

        assertThat(productRepository.count()).isGreaterThanOrEqualTo(4);
        assertThat(orderRepository.findByTenantIdAndPrincipalIdOrderByCreatedAtDesc("tenant-a", "user-1"))
                .extracting(com.example.nlapi.persistence.DemoOrderEntity::getOrderId)
                .contains("ORD-1001", "ORD-1002");
    }

    @Test
    void shouldFilterCapabilitiesStrictlyByCallerScopes() {
        List<CapabilityDescriptor> readOnly = selector.selectForCaller("tenant-a", Set.of("orders:read"), "show orders");
        assertThat(readOnly)
                .extracting(CapabilityDescriptor::id)
                .containsExactlyInAnyOrder("orders.search", "orders.get_status");

        List<CapabilityDescriptor> noScopes = selector.selectForCaller("tenant-a", Set.of(), "show orders");
        assertThat(noScopes).isEmpty();
    }

    @Test
    void shouldApplyRuntimeKillSwitchImmediately() {
        registry.updateRuntimeStatus("tickets.create", "1.0", RuntimeStatus.DISABLED, "test-admin");
        try {
            List<CapabilityDescriptor> available = selector.selectForCaller("tenant-a", Set.of("tickets:write"), "create ticket");
            assertThat(available).isEmpty();
        } finally {
            registry.updateRuntimeStatus("tickets.create", "1.0", RuntimeStatus.ACTIVE, "test-admin");
        }
        assertThat(selector.selectForCaller("tenant-a", Set.of("tickets:write"), "create ticket"))
                .extracting(CapabilityDescriptor::id)
                .containsExactly("tickets.create");
    }
}
