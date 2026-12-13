package com.example.nlapi.policy;

import com.example.nlapi.llm.LlmDecision;
import com.example.nlapi.llm.LlmPlanProposal;
import com.example.nlapi.security.CallerContext;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class ValidationPolicyPipelinePhase3Test {

    @Autowired
    private ValidationPolicyPipeline pipeline;

    private final CallerContext user1 = new CallerContext(
            "tenant-a", "user-1", Set.of("orders:read", "orders:write", "tickets:write"), Set.of("USER"));

    @Test
    void shouldRejectForeignResourceBeforeClarificationToPreventBolaOracle() {
        // User-1 supplies user-2's address (ADDR-HOME-2) while quantity is still missing.
        // Stage 2 MUST reject with NL-006 BEFORE asking for clarification!
        LlmPlanProposal proposal = new LlmPlanProposal(
                LlmDecision.NEEDS_CLARIFICATION, "orders.create", "1.0",
                Map.of("productId", "P501", "deliveryAddressId", "ADDR-HOME-2"),
                List.of("quantity", "deliveryType"), List.of(),
                "How many units?", 0.93, "Create order"
        );

        ValidationOutcome outcome = pipeline.evaluate("req-bola-1", user1, proposal, 1, 3, false);
        assertThat(outcome).isInstanceOf(ValidationOutcome.Rejected.class);
        ValidationOutcome.Rejected rej = (ValidationOutcome.Rejected) outcome;
        assertThat(rej.errorCode()).isEqualTo(NlErrorCode.NL_006);
    }

    @Test
    void shouldRejectExtraPropertiesAndOutOfRangeValuesViaJsonSchema202012() {
        LlmPlanProposal proposal = new LlmPlanProposal(
                LlmDecision.MATCHED, "orders.create", "1.0",
                Map.of(
                        "productId", "P501",
                        "quantity", 999,                 // max is 50
                        "deliveryType", "DRONE",         // invalid enum
                        "deliveryAddressId", "ADDR-HOME-1",
                        "injectedAdminFlag", true        // additionalProperties: false
                ),
                List.of(), List.of(), null, 0.97, "Create order"
        );

        ValidationOutcome outcome = pipeline.evaluate("req-schema-1", user1, proposal, 1, 3, false);
        assertThat(outcome).isInstanceOf(ValidationOutcome.Rejected.class);
        ValidationOutcome.Rejected rej = (ValidationOutcome.Rejected) outcome;
        assertThat(rej.errorCode()).isEqualTo(NlErrorCode.NL_005);
        assertThat(rej.violations()).hasSizeGreaterThanOrEqualTo(3);
    }

    @Test
    void shouldRejectOutOfStockProductInStage5DomainValidation() {
        LlmPlanProposal proposal = new LlmPlanProposal(
                LlmDecision.MATCHED, "orders.create", "1.0",
                Map.of("productId", "P504", "quantity", 1, "deliveryType", "STANDARD", "deliveryAddressId", "ADDR-HOME-1"),
                List.of(), List.of(), null, 0.95, "Order out of stock item"
        );

        ValidationOutcome outcome = pipeline.evaluate("req-stock-1", user1, proposal, 1, 3, false);
        assertThat(outcome).isInstanceOf(ValidationOutcome.Rejected.class);
        ValidationOutcome.Rejected rej = (ValidationOutcome.Rejected) outcome;
        assertThat(rej.errorCode()).isEqualTo(NlErrorCode.NL_005);
        assertThat(rej.violations()).anyMatch(v -> "INSUFFICIENT_STOCK".equals(v.code()));
    }

    @Test
    void shouldRejectWhenCallerLacksCapabilityScopeEvenIfLlmMatched() {
        CallerContext readOnlyUser = new CallerContext("tenant-a", "user-1", Set.of("orders:read"), Set.of("USER"));
        LlmPlanProposal proposal = new LlmPlanProposal(
                LlmDecision.MATCHED, "tickets.create", "1.0",
                Map.of("subject", "Help", "category", "IT", "priority", "LOW", "description", "Help needed"),
                List.of(), List.of(), null, 0.95, "Create ticket"
        );

        ValidationOutcome outcome = pipeline.evaluate("req-scope-1", readOnlyUser, proposal, 1, 3, false);
        assertThat(outcome).isInstanceOf(ValidationOutcome.Rejected.class);
        assertThat(((ValidationOutcome.Rejected) outcome).errorCode()).isEqualTo(NlErrorCode.NL_006);
    }
}
