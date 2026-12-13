package com.example.nlapi.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/**
 * Low-cardinality Micrometer metrics (TPRD-001 §12.2).
 * Never attach requestId, principalId, correlationId, or raw prompts as tags.
 */
@Component
public class NlApiMetrics {

    private final MeterRegistry registry;

    public NlApiMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void recordRequest(String tenant, String capability, String status, String errorCode, long durationMs) {
        String capTag = capability != null ? capability : "none";
        String errTag = errorCode != null ? errorCode : "none";
        Counter.builder("nlapi.requests.total")
                .tag("tenant", tenant)
                .tag("capability", capTag)
                .tag("status", status)
                .tag("error_code", errTag)
                .register(registry)
                .increment();
        Timer.builder("nlapi.request.duration")
                .tag("capability", capTag)
                .tag("status", status)
                .register(registry)
                .record(durationMs, TimeUnit.MILLISECONDS);
    }

    public void recordLlmCall(String provider, String model, String promptVersion, String outcome,
                              int promptTokens, int completionTokens, long latencyMs) {
        Counter.builder("nlapi.llm.calls.total")
                .tag("provider", provider)
                .tag("model", model)
                .tag("prompt_version", promptVersion)
                .tag("outcome", outcome)
                .register(registry)
                .increment();
        Timer.builder("nlapi.llm.duration")
                .tag("provider", provider)
                .tag("model", model)
                .register(registry)
                .record(latencyMs, TimeUnit.MILLISECONDS);
        if (promptTokens > 0) {
            Counter.builder("nlapi.llm.tokens.total")
                    .tag("provider", provider)
                    .tag("model", model)
                    .tag("direction", "in")
                    .register(registry)
                    .increment(promptTokens);
        }
        if (completionTokens > 0) {
            Counter.builder("nlapi.llm.tokens.total")
                    .tag("provider", provider)
                    .tag("model", model)
                    .tag("direction", "out")
                    .register(registry)
                    .increment(completionTokens);
        }
    }

    public void recordValidationFailure(String capability, String errorCode) {
        Counter.builder("nlapi.validation.failures.total")
                .tag("capability", capability != null ? capability : "none")
                .tag("error_code", errorCode)
                .register(registry)
                .increment();
    }

    public void recordConfirmation(String capability, String outcome) {
        Counter.builder("nlapi.confirmation.events.total")
                .tag("capability", capability != null ? capability : "none")
                .tag("outcome", outcome)
                .register(registry)
                .increment();
    }
}
