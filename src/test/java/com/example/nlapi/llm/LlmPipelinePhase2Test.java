package com.example.nlapi.llm;

import com.example.nlapi.config.NlApiProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class LlmPipelinePhase2Test {

    @Autowired
    private LlmInterpretationService interpretationService;

    @Autowired
    private PromptRegistry promptRegistry;

    @Autowired
    private ObjectMapper objectMapper;

    private WireMockServer wireMock;

    @AfterEach
    void tearDown() {
        if (wireMock != null) {
            wireMock.stop();
        }
    }

    @Test
    void shouldInterpretValidIntentAndFailClosedOnMalformedOutput() {
        String systemPrompt = promptRegistry.buildSystemPrompt(List.of());
        String userPayload = promptRegistry.buildInitialUserPayload("en-IN", "Check status of order ORD-1001");

        LlmInterpretationService.InterpretedPlanResult result =
                interpretationService.interpret("corr-test-1", systemPrompt, userPayload);

        assertThat(result.proposal().decision()).isEqualTo(LlmDecision.MATCHED);
        assertThat(result.proposal().capabilityId()).isEqualTo("orders.get_status");
        assertThat(result.proposal().arguments()).containsEntry("orderId", "ORD-1001");
        assertThat(result.promptChecksum()).hasSize(64);

        // Malformed output must fail closed after bounded repair retry
        String badPayload = promptRegistry.buildInitialUserPayload("en-IN", "[SIMULATE_MALFORMED_JSON]");
        assertThatThrownBy(() -> interpretationService.interpret("corr-test-2", systemPrompt, badPayload))
                .isInstanceOf(LlmStructuredOutputException.class);
    }

    @Test
    void shouldCallOpenAiCompatibleEndpointOverHttpAndMapErrors() {
        wireMock = new WireMockServer(wireMockConfig().dynamicPort());
        wireMock.start();

        String planJson = """
                {
                  "decision": "MATCHED",
                  "capabilityId": "orders.search",
                  "capabilityVersion": "1.0",
                  "arguments": {"status": "SHIPPED"},
                  "missingFields": [],
                  "ambiguities": [],
                  "clarificationQuestion": null,
                  "confidence": 0.95,
                  "summary": "List shipped orders"
                }
                """;
        String openAiBody = """
                {
                  "id": "chatcmpl-123",
                  "model": "gpt-4o-mini",
                  "choices": [
                    {
                      "finish_reason": "stop",
                      "message": { "role": "assistant", "content": %s }
                    }
                  ],
                  "usage": { "prompt_tokens": 120, "completion_tokens": 45 }
                }
                """.formatted(toJsonString(planJson));

        wireMock.stubFor(post(urlEqualTo("/chat/completions"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(openAiBody)));

        NlApiProperties props = new NlApiProperties(
                null,
                new NlApiProperties.Llm("openai", wireMock.baseUrl(), "test-key", "gpt-4o-mini", "v1", 0.0, 4096, 1024, 1, Duration.ofSeconds(5)),
                null, null, null
        );
        OpenAiCompatibleLlmProvider provider = new OpenAiCompatibleLlmProvider(props, objectMapper);

        LlmInterpretationResponse response = provider.interpret(new LlmInterpretationRequest(
                "corr-wm-1", "gpt-4o-mini", "v1", "checksum",
                "system", "user", "{}", 4096, 1024, 0.0, Duration.ofSeconds(5)
        ));

        assertThat(response.providerId()).isEqualTo("openai");
        assertThat(response.promptTokens()).isEqualTo(120);
        assertThat(response.completionTokens()).isEqualTo(45);
        assertThat(response.finishReason()).isEqualTo(FinishReason.STOP);
        assertThat(response.rawJson()).contains("\"orders.search\"");

        // Verify 429 maps to LlmTransientException
        wireMock.stubFor(post(urlEqualTo("/chat/completions"))
                .willReturn(aResponse().withStatus(429).withBody("{\"error\":\"rate_limited\"}")));

        assertThatThrownBy(() -> provider.interpret(new LlmInterpretationRequest(
                "corr-wm-2", "gpt-4o-mini", "v1", "checksum",
                "system", "user", "{}", 4096, 1024, 0.0, Duration.ofSeconds(5)
        ))).isInstanceOf(LlmTransientException.class);
    }

    private String toJsonString(String raw) {
        try {
            return objectMapper.writeValueAsString(raw);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
