package com.example.nlapi.security;

import com.example.nlapi.config.NlApiProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Local/Test authentication filter (enabled only when nlapi.security.dev-header-auth-enabled=true).
 * Accepts either:
 *  - Headers: X-Dev-Principal (required), X-Dev-Tenant (default: tenant-a), X-Dev-Scopes, X-Dev-Roles
 *  - OR Authorization: Bearer dev:<tenant>:<principal>:<comma-scopes>[:<comma-roles>]
 * Requests with neither remain unauthenticated and receive 401 Unauthorized.
 */
@Component
public class DevHeaderAuthenticationFilter extends OncePerRequestFilter {

    private final NlApiProperties properties;

    public DevHeaderAuthenticationFilter(NlApiProperties properties) {
        this.properties = properties;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (properties.security().devHeaderAuthEnabled()
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            CallerContext caller = resolveCaller(request);
            if (caller != null) {
                List<SimpleGrantedAuthority> authorities = caller.roles().stream()
                        .map(r -> r.startsWith("ROLE_") ? r : "ROLE_" + r)
                        .map(SimpleGrantedAuthority::new)
                        .toList();
                UsernamePasswordAuthenticationToken auth =
                        new UsernamePasswordAuthenticationToken(caller, null, authorities);
                SecurityContextHolder.getContext().setAuthentication(auth);
            }
        }
        filterChain.doFilter(request, response);
    }

    private CallerContext resolveCaller(HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer dev:")) {
            String tokenBody = authHeader.substring("Bearer dev:".length()).trim();
            if (!tokenBody.isBlank()) {
                // Shorthand: "Bearer dev:user-1" -> tenant-a, all default dev scopes, USER role
                if (!tokenBody.contains("|")) {
                    return new CallerContext(
                            "tenant-a",
                            tokenBody,
                            Set.of("orders:read", "orders:write", "tickets:write"),
                            Set.of("USER")
                    );
                }
                // Full format: "Bearer dev:<tenant>|<principal>|<comma-scopes>[|<comma-roles>]"
                String[] parts = tokenBody.split("\\|", -1);
                if (parts.length >= 2 && !parts[0].isBlank() && !parts[1].isBlank()) {
                    Set<String> scopes = (parts.length >= 3 && !parts[2].isBlank())
                            ? parseCsv(parts[2])
                            : Set.of("orders:read", "orders:write", "tickets:write");
                    Set<String> roles = (parts.length >= 4 && !parts[3].isBlank())
                            ? parseCsv(parts[3])
                            : Set.of("USER");
                    return new CallerContext(parts[0].trim(), parts[1].trim(), scopes, roles);
                }
            }
        }

        String principal = request.getHeader("X-Dev-Principal");
        if (principal != null && !principal.isBlank()) {
            String tenant = request.getHeader("X-Dev-Tenant");
            tenant = (tenant != null && !tenant.isBlank()) ? tenant.trim() : "tenant-a";
            String scopesHeader = request.getHeader("X-Dev-Scopes");
            Set<String> scopes = (scopesHeader != null)
                    ? parseCsv(scopesHeader)
                    : Set.of("orders:read", "orders:write", "tickets:write");
            String rolesHeader = request.getHeader("X-Dev-Roles");
            Set<String> roles = (rolesHeader != null && !rolesHeader.isBlank())
                    ? parseCsv(rolesHeader)
                    : Set.of("USER");
            return new CallerContext(tenant, principal.trim(), scopes, roles);
        }
        return null;
    }

    private static Set<String> parseCsv(String csv) {
        if (csv == null || csv.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(s -> !s.isBlank())
                .collect(Collectors.toUnmodifiableSet());
    }
}
