package com.example.nlapi.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI nlApiOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("AI Intent Engine")
                        .version("1.0.0")
                        .description("AI Intent Engine — Governed natural-language POST API translating human intent into validated, authorized, schema-conformant domain operations (TPRD-001)."))
                .addSecurityItem(new SecurityRequirement().addList("bearerAuth"))
                .components(new Components()
                        .addSecuritySchemes("bearerAuth", new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Local dev mode: paste `dev:user-1` (default user) or `dev:tenant-a|admin-1|orders:read,orders:write,tickets:write|ADMIN` (admin).")));
    }
}
