package com.example.nlapi.catalog;

import java.util.List;
import java.util.Set;

public interface CapabilitySelector {
    List<CapabilityDescriptor> selectForCaller(String tenantId, Set<String> callerScopes, String sanitizedIntent);
}
