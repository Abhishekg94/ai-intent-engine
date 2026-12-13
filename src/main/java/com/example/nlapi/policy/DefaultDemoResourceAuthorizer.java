package com.example.nlapi.policy;

import com.example.nlapi.persistence.DemoAddressRepository;
import com.example.nlapi.persistence.DemoOrderRepository;
import com.example.nlapi.security.CallerContext;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Stage 2 Pre-Clarification Resource Authorizer (anti-BOLA / anti-IDOR guard).
 * Checks ownership of referenced resource IDs BEFORE returning clarification prompts or executing actions.
 */
@Component
public class DefaultDemoResourceAuthorizer implements ResourceAuthorizer {

    private final DemoOrderRepository orderRepository;
    private final DemoAddressRepository addressRepository;

    public DefaultDemoResourceAuthorizer(DemoOrderRepository orderRepository,
                                         DemoAddressRepository addressRepository) {
        this.orderRepository = orderRepository;
        this.addressRepository = addressRepository;
    }

    @Override
    public AuthzDecision authorize(CallerContext caller, String capabilityId, Map<String, Object> candidateArguments) {
        if (candidateArguments == null || candidateArguments.isEmpty()) {
            return AuthzDecision.allow();
        }

        // Check orderId ownership if present
        Object orderIdObj = candidateArguments.get("orderId");
        if (orderIdObj instanceof String orderId && !orderId.isBlank()) {
            boolean owned = orderRepository
                    .findByOrderIdAndTenantIdAndPrincipalId(orderId, caller.tenantId(), caller.principalId())
                    .isPresent();
            if (!owned) {
                return AuthzDecision.deny("RESOURCE_ORDER_NOT_OWNED");
            }
        }

        // Check deliveryAddressId ownership if present
        Object addrIdObj = candidateArguments.get("deliveryAddressId");
        if (addrIdObj instanceof String addrId && !addrId.isBlank()) {
            boolean owned = addressRepository
                    .findByAddressIdAndTenantIdAndPrincipalId(addrId, caller.tenantId(), caller.principalId())
                    .isPresent();
            if (!owned) {
                return AuthzDecision.deny("RESOURCE_ADDRESS_NOT_OWNED");
            }
        }

        return AuthzDecision.allow();
    }
}
