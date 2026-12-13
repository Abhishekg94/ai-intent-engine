package com.example.nlapi.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "nlapi")
public record NlApiProperties(
        Orchestrator orchestrator,
        Llm llm,
        Privacy privacy,
        Quotas quotas,
        Security security
) {
    public NlApiProperties {
        orchestrator = orchestrator != null ? orchestrator : new Orchestrator(3, Duration.ofMinutes(15), Duration.ofMinutes(5), 2000, 16384);
        llm = llm != null ? llm : new Llm("mock", "https://api.openai.com/v1", "", "gpt-4o-mini", "v1", 0.0, 4096, 1024, 1, Duration.ofSeconds(8));
        privacy = privacy != null ? privacy : new Privacy(false, Duration.ofMinutes(20));
        quotas = quotas != null ? quotas : new Quotas(2_000_000L, 60);
        security = security != null ? security : new Security("local-dev-hmac-secret-change-in-prod-32bytes", true);
    }

    public record Orchestrator(
            int maxClarificationTurns,
            Duration clarificationTtl,
            Duration defaultConfirmationTtl,
            int maxIntentChars,
            int maxRequestBytes
    ) {}

    public record Llm(
            String provider,          // mock | openai | gemini
            String baseUrl,
            String apiKey,
            String modelId,
            String promptVersion,
            double temperature,
            int maxInputTokens,
            int maxOutputTokens,
            int maxRepairRetries,
            Duration timeout
    ) {}

    public record Privacy(
            boolean persistRawPrompts,
            Duration piiVaultTtl
    ) {}

    public record Quotas(
            long defaultTenantDailyTokens,
            int defaultCallerRpm
    ) {}

    public record Security(
            String hmacSecret,
            boolean devHeaderAuthEnabled
    ) {}
}
