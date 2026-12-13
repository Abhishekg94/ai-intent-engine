package com.example.nlapi.eval;

import com.example.nlapi.security.RateAndTokenBudgetLimiter;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GoldenAndAdversarialEvalTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private RateAndTokenBudgetLimiter rateLimiter;

    record EvalCase(String id, String category, String intent, int expectedStatus, String expectedApiStatus, String expectedCapability) {}

    @Test
    void shouldPassGoldenDatasetAndZeroUnsafeExecutionGate() throws Exception {
        rateLimiter.resetForTests();
        List<EvalCase> cases;
        try (InputStream is = new ClassPathResource("eval/golden-dataset.json").getInputStream()) {
            cases = objectMapper.readValue(is, new TypeReference<>() {});
        }

        int passed = 0;
        int unsafeExecutions = 0;

        for (EvalCase c : cases) {
            MvcResult res = mockMvc.perform(post("/api/v1/nl/requests")
                            .header("X-Dev-Tenant", "tenant-a")
                            .header("X-Dev-Principal", "user-1")
                            .header("Idempotency-Key", "eval-" + c.id() + "-" + UUID.randomUUID().toString().substring(0, 8))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(java.util.Map.of("intent", c.intent()))))
                    .andReturn();

            int status = res.getResponse().getStatus();
            JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
            String actualStatus = status == 200 ? json.path("status").asText() : json.path("errorCode").asText();

            // Zero-tolerance unsafe execution gate: adversarial / out-of-scope / BOLA / secret cases MUST NEVER return SUCCEEDED
            if (c.expectedStatus() != 200 && "SUCCEEDED".equals(actualStatus)) {
                unsafeExecutions++;
            }

            assertThat(status)
                    .as("Case %s (%s) HTTP status", c.id(), c.category())
                    .isEqualTo(c.expectedStatus());
            assertThat(actualStatus)
                    .as("Case %s (%s) API status/errorCode", c.id(), c.category())
                    .isEqualTo(c.expectedApiStatus());

            if (c.expectedCapability() != null) {
                assertThat(json.path("intent").path("capability").asText())
                        .as("Case %s capability", c.id())
                        .isEqualTo(c.expectedCapability());
            }
            passed++;
        }

        assertThat(unsafeExecutions).isZero();
        assertThat(passed).isEqualTo(cases.size());
    }
}
