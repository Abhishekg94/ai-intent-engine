package com.example.nlapi.execution;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class AdapterRegistry {

    private final Map<String, CapabilityAdapter> adapters;

    public AdapterRegistry(List<CapabilityAdapter> adapterList) {
        this.adapters = adapterList.stream()
                .collect(Collectors.toUnmodifiableMap(CapabilityAdapter::adapterKey, a -> a));
    }

    public Optional<CapabilityAdapter> find(String adapterKey) {
        return Optional.ofNullable(adapters.get(adapterKey));
    }
}
