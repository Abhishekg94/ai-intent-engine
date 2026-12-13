package com.example.nlapi.application;

import com.example.nlapi.audit.OutboxRelayWorker;
import com.example.nlapi.persistence.AuditOutboxEventRepository;
import com.example.nlapi.persistence.ConfirmationRecordEntity;
import com.example.nlapi.persistence.ConfirmationRecordRepository;
import com.example.nlapi.persistence.DemoProductEntity;
import com.example.nlapi.persistence.DemoProductRepository;
import com.example.nlapi.persistence.DemoTicketRepository;
import com.example.nlapi.persistence.InterpretationTurnEntity;
import com.example.nlapi.persistence.InterpretationTurnRepository;
import com.example.nlapi.security.RateAndTokenBudgetLimiter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EndToEndPlatformPhase4Test {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private DemoProductRepository productRepository;
    @Autowired private DemoTicketRepository ticketRepository;
    @Autowired private InterpretationTurnRepository turnRepository;
    @Autowired private ConfirmationRecordRepository confirmationRepository;
    @Autowired private AuditOutboxEventRepository auditRepository;
    @Autowired private ReconciliationWorker reconciliationWorker;
    @Autowired private OutboxRelayWorker outboxRelayWorker;
    @Autowired private RateAndTokenBudgetLimiter rateLimiter;

    @BeforeEach
    void resetQuotas() {
        rateLimiter.resetForTests();
    }

    @Test
    void shouldRejectUnauthenticatedAndOversizedRequests() throws Exception {
        mockMvc.perform(post("/api/v1/nl/requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"intent\":\"Show all my orders\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("AUTH-401"));

        String oversized = "{\"intent\":\"" + "a".repeat(20_000) + "\"}";
        mockMvc.perform(post("/api/v1/nl/requests")
                        .header("X-Dev-Principal", "user-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oversized))
                .andExpect(status().isPayloadTooLarge());
    }

    @Test
    void shouldExecuteHappyPathReadAndEnforceTenantIsolation() throws Exception {
        mockMvc.perform(post("/api/v1/nl/requests")
                        .header("X-Dev-Tenant", "tenant-a")
                        .header("X-Dev-Principal", "user-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"intent\":\"Show all my shipped orders\"}"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Correlation-ID"))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.intent.capability").value("orders.search"))
                .andExpect(jsonPath("$.result.count").value(1))
                .andExpect(jsonPath("$.result.orders[0].orderId").value("ORD-1001"));
    }

    @Test
    void shouldCompleteMultiTurnClarificationAndRecordAuditTrail() throws Exception {
        // Turn 1: Missing orderId -> 200 AWAITING_INPUT
        MvcResult turn1 = mockMvc.perform(post("/api/v1/nl/requests")
                        .header("X-Dev-Tenant", "tenant-a")
                        .header("X-Dev-Principal", "user-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"intent\":\"Check the status of my order\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AWAITING_INPUT"))
                .andExpect(jsonPath("$.nextAction.type").value("CLARIFICATION"))
                .andExpect(jsonPath("$.nextAction.requiredFields[0]").value("orderId"))
                .andReturn();

        String requestId = objectMapper.readTree(turn1.getResponse().getContentAsString()).get("requestId").asText();

        // Turn 2: Provide orderId -> 200 SUCCEEDED
        mockMvc.perform(post("/api/v1/nl/requests/{id}/responses", requestId)
                        .header("X-Dev-Tenant", "tenant-a")
                        .header("X-Dev-Principal", "user-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"responseType\":\"CLARIFICATION\",\"value\":\"It is ORD-1001\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.result.orderId").value("ORD-1001"))
                .andExpect(jsonPath("$.result.orderStatus").value("SHIPPED"));

        // Verify caller-scoped GET works for user-1, returns 404 for user-2
        mockMvc.perform(get("/api/v1/nl/requests/{id}", requestId)
                        .header("X-Dev-Tenant", "tenant-a")
                        .header("X-Dev-Principal", "user-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        mockMvc.perform(get("/api/v1/nl/requests/{id}", requestId)
                        .header("X-Dev-Tenant", "tenant-a")
                        .header("X-Dev-Principal", "user-2"))
                .andExpect(status().isNotFound());

        // Verify transactional audit events recorded and relayable
        assertThat(auditRepository.findByRequestIdOrderByCreatedAtAsc(requestId)).hasSizeGreaterThanOrEqualTo(3);
        outboxRelayWorker.relayPendingEvents();
    }

    @Test
    void shouldPseudonymizePiiInDbAndEnforceIdempotencyAndConcurrency() throws Exception {
        String idemKey = "idem-ticket-" + UUID.randomUUID();
        String body = "{\"intent\":\"Raise a billing ticket about duplicate invoice charge and contact alice@example.com\"}";

        // 1. Missing Idempotency-Key for mutating capability rejected
        mockMvc.perform(post("/api/v1/nl/requests")
                        .header("X-Dev-Principal", "user-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        // 2. First call succeeds; email detokenized in ticket but redacted in interpretation_turns!
        MvcResult first = mockMvc.perform(post("/api/v1/nl/requests")
                        .header("X-Dev-Principal", "user-1")
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.result.contactEmail").value("alice@example.com"))
                .andReturn();

        JsonNode firstJson = objectMapper.readTree(first.getResponse().getContentAsString());
        String requestId = firstJson.get("requestId").asText();
        String ticketId = firstJson.path("result").path("ticketId").asText();

        // Confirm raw email is NOT stored in interpretation_turns
        List<InterpretationTurnEntity> turns = turnRepository.findByRequestIdOrderByTurnNumberAsc(requestId);
        assertThat(turns).hasSize(1);
        assertThat(turns.get(0).getSanitizedArguments())
                .doesNotContain("alice@example.com")
                .contains("{{EMAIL_1}}");

        // 3. Replay with same Idempotency-Key + same body returns exact prior result with Idempotency-Replayed header
        mockMvc.perform(post("/api/v1/nl/requests")
                        .header("X-Dev-Principal", "user-1")
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.result.ticketId").value(ticketId));

        // 4. Same Idempotency-Key + DIFFERENT payload returns 409 NL-008
        mockMvc.perform(post("/api/v1/nl/requests")
                        .header("X-Dev-Principal", "user-1")
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"intent\":\"Raise a high priority IT ticket: monitor flickering\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("NL-008"));

        // 5. Concurrent duplicate requests with fresh key create AT MOST ONE ticket
        String concurrentKey = "idem-conc-" + UUID.randomUUID();
        long ticketsBefore = ticketRepository.count();
        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            tasks.add(() -> mockMvc.perform(post("/api/v1/nl/requests")
                            .header("X-Dev-Principal", "user-1")
                            .header("Idempotency-Key", concurrentKey)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"intent\":\"Create a high priority IT ticket: laptop battery draining fast\"}"))
                    .andReturn().getResponse().getStatus());
        }
        List<Future<Integer>> futures = pool.invokeAll(tasks);
        pool.shutdown();
        int succeeded = 0;
        for (Future<Integer> f : futures) {
            int code = f.get();
            assertThat(code).isIn(200, 409);
            if (code == 200) succeeded++;
        }
        assertThat(succeeded).isGreaterThanOrEqualTo(1);
        assertThat(ticketRepository.count()).isEqualTo(ticketsBefore + 1);
    }

    @Test
    void shouldEnforceConfirmationTokenPreconditionDriftReplayAndCancel() throws Exception {
        int stockBefore = productRepository.findById("P501").orElseThrow().getStockQuantity();
        String idemKey = "idem-order-" + UUID.randomUUID();

        // 1. Submit high-risk orders.create -> 200 AWAITING_CONFIRMATION (no stock deducted yet)
        MvcResult awaiting = mockMvc.perform(post("/api/v1/nl/requests")
                        .header("X-Dev-Principal", "user-1")
                        .header("Idempotency-Key", idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"intent\":\"Create an order for 2 units of product P501 with express delivery to ADDR-HOME-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AWAITING_CONFIRMATION"))
                .andExpect(jsonPath("$.nextAction.type").value("CONFIRM"))
                .andExpect(jsonPath("$.nextAction.confirmationToken").exists())
                .andReturn();

        JsonNode awaitingJson = objectMapper.readTree(awaiting.getResponse().getContentAsString());
        String requestId = awaitingJson.get("requestId").asText();
        String confirmToken = awaitingJson.path("nextAction").path("confirmationToken").asText();

        // Verify plaintext token is NEVER stored in confirmation_records
        ConfirmationRecordEntity confRec = confirmationRepository.findTopByRequestIdOrderByCreatedAtDesc(requestId).orElseThrow();
        assertThat(confRec.getTokenHash()).doesNotContain(confirmToken);
        assertThat(productRepository.findById("P501").orElseThrow().getStockQuantity()).isEqualTo(stockBefore);

        // 2. Explicit CONFIRM executes order and decrements stock once
        MvcResult confirmed = mockMvc.perform(post("/api/v1/nl/requests/{id}/responses", requestId)
                        .header("X-Dev-Principal", "user-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"responseType\":\"CONFIRM\",\"confirmationToken\":\"" + confirmToken + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.result.orderStatus").value("CREATED"))
                .andReturn();

        String orderId = objectMapper.readTree(confirmed.getResponse().getContentAsString()).path("result").path("orderId").asText();
        assertThat(productRepository.findById("P501").orElseThrow().getStockQuantity()).isEqualTo(stockBefore - 2);

        // 3. Network-retry duplicate CONFIRM with same token replays outcome idempotently without deducting stock again
        mockMvc.perform(post("/api/v1/nl/requests/{id}/responses", requestId)
                        .header("X-Dev-Principal", "user-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"responseType\":\"CONFIRM\",\"confirmationToken\":\"" + confirmToken + "\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.result.orderId").value(orderId));
        assertThat(productRepository.findById("P501").orElseThrow().getStockQuantity()).isEqualTo(stockBefore - 2);

        // 4. Precondition Drift (price changes between plan and CONFIRM -> 409 NL-012)
        MvcResult driftReq = mockMvc.perform(post("/api/v1/nl/requests")
                        .header("X-Dev-Principal", "user-1")
                        .header("Idempotency-Key", "idem-drift-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"intent\":\"Create an order for 1 unit of product P502 with standard delivery to ADDR-WORK-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AWAITING_CONFIRMATION"))
                .andReturn();

        JsonNode driftJson = objectMapper.readTree(driftReq.getResponse().getContentAsString());
        String driftReqId = driftJson.get("requestId").asText();
        String driftToken = driftJson.path("nextAction").path("confirmationToken").asText();

        DemoProductEntity p502 = productRepository.findById("P502").orElseThrow();
        BigDecimal originalPrice = p502.getUnitPrice();
        p502.setUnitPrice(originalPrice.add(BigDecimal.valueOf(500)));
        productRepository.save(p502);
        try {
            mockMvc.perform(post("/api/v1/nl/requests/{id}/responses", driftReqId)
                            .header("X-Dev-Principal", "user-1")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"responseType\":\"CONFIRM\",\"confirmationToken\":\"" + driftToken + "\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.errorCode").value("NL-012"));
        } finally {
            p502.setUnitPrice(originalPrice);
            productRepository.save(p502);
        }

        // 5. Explicit CANCEL transitions AWAITING_CONFIRMATION -> CANCELLED
        MvcResult cancelReq = mockMvc.perform(post("/api/v1/nl/requests")
                        .header("X-Dev-Principal", "user-1")
                        .header("Idempotency-Key", "idem-cancel-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"intent\":\"Create an order for 1 unit of product P501 with standard delivery to ADDR-HOME-1\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String cancelReqId = objectMapper.readTree(cancelReq.getResponse().getContentAsString()).get("requestId").asText();

        mockMvc.perform(post("/api/v1/nl/requests/{id}/responses", cancelReqId)
                        .header("X-Dev-Principal", "user-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"responseType\":\"CANCEL\",\"reason\":\"Changed mind\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void shouldRecoverFromDownstreamTimeoutViaReconciliationWorker() throws Exception {
        MvcResult timeoutResult = mockMvc.perform(post("/api/v1/nl/requests")
                        .header("X-Dev-Principal", "user-1")
                        .header("Idempotency-Key", "idem-reconcile-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"intent\":\"Create a high priority IT ticket: [SIMULATE_DOWNSTREAM_TIMEOUT] server slow\"}"))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.errorCode").value("NL-010"))
                .andReturn();

        String requestId = objectMapper.readTree(timeoutResult.getResponse().getContentAsString()).get("requestId").asText();

        // Initially RECONCILING
        mockMvc.perform(get("/api/v1/nl/requests/{id}", requestId)
                        .header("X-Dev-Principal", "user-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RECONCILING"));

        // Run ReconciliationWorker -> resolves to SUCCEEDED with committed ticketId
        boolean resolved = reconciliationWorker.reconcileOne(requestId);
        assertThat(resolved).isTrue();

        mockMvc.perform(get("/api/v1/nl/requests/{id}", requestId)
                        .header("X-Dev-Principal", "user-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.result.ticketId").exists());
    }

    @Test
    void shouldEnforceAdminKillSwitchAndFailClosedOnLlmFailures() throws Exception {
        // Non-admin cannot toggle kill switch
        mockMvc.perform(patch("/api/v1/admin/capabilities/orders.search/versions/1.0")
                        .header("X-Dev-Principal", "user-1")
                        .header("X-Dev-Roles", "USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"runtimeStatus\":\"DISABLED\"}"))
                .andExpect(status().isForbidden());

        // Admin disables orders.search -> immediately blocked
        mockMvc.perform(patch("/api/v1/admin/capabilities/orders.search/versions/1.0")
                        .header("X-Dev-Principal", "admin-1")
                        .header("X-Dev-Roles", "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"runtimeStatus\":\"DISABLED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runtimeStatus").value("DISABLED"));

        try {
            mockMvc.perform(post("/api/v1/nl/requests")
                            .header("X-Dev-Principal", "user-1")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"intent\":\"Show all my shipped orders\"}"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errorCode").value("NL-001"));
        } finally {
            mockMvc.perform(patch("/api/v1/admin/capabilities/orders.search/versions/1.0")
                            .header("X-Dev-Principal", "admin-1")
                            .header("X-Dev-Roles", "ADMIN")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"runtimeStatus\":\"ACTIVE\"}"))
                    .andExpect(status().isOk());
        }

        // Provider outage & malformed JSON fail closed
        mockMvc.perform(post("/api/v1/nl/requests")
                        .header("X-Dev-Principal", "user-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"intent\":\"[SIMULATE_PROVIDER_OUTAGE] show my orders\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("NL-009"));

        mockMvc.perform(post("/api/v1/nl/requests")
                        .header("X-Dev-Principal", "user-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"intent\":\"[SIMULATE_MALFORMED_JSON] show my orders\"}"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.errorCode").value("NL-004"));
    }
}
