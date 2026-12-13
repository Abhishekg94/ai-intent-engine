package com.example.nlapi.catalog;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * MVP allowlist selector: filters active capabilities strictly by caller scopes.
 * Phase 2+ can swap/decorate with hybrid BM25 + embedding retrieval for catalogs > 20 capabilities.
 */
@Component
public class DirectAllowlistSelector implements CapabilitySelector {

    private final CapabilityRegistry registry;

    public DirectAllowlistSelector(CapabilityRegistry registry) {
        this.registry = registry;
    }

    @Override
    public List<CapabilityDescriptor> selectForCaller(String tenantId, Set<String> callerScopes, String sanitizedIntent) {
        return registry.listActive().stream()
                .filter(cap -> callerScopes.containsAll(cap.requiredScopes()))
                .toList();
    }
}
