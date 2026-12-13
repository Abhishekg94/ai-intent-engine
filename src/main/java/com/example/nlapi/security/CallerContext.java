package com.example.nlapi.security;

import java.util.Set;

public record CallerContext(
        String tenantId,
        String principalId,
        Set<String> scopes,
        Set<String> roles
) {
    public CallerContext {
        scopes = scopes != null ? Set.copyOf(scopes) : Set.of();
        roles = roles != null ? Set.copyOf(roles) : Set.of();
    }

    public boolean hasScope(String scope) {
        return scopes.contains(scope);
    }

    public boolean hasRole(String role) {
        return roles.contains(role);
    }
}
