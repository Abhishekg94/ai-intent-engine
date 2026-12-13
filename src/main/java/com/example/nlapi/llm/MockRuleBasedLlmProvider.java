package com.example.nlapi.llm;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Deterministic offline LLM provider for local H2 execution, unit/E2E tests, and golden-set testing
 * without requiring an external LLM API key.
 */
@Component("mockLlmProvider")
public class MockRuleBasedLlmProvider implements LlmProvider {

    private static final Pattern ORDER_ID_PATTERN = Pattern.compile("\\b(ORD-[A-Za-z0-9-]{3,24})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern PRODUCT_ID_PATTERN = Pattern.compile("\\b(P[0-9]{3,6})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern ADDRESS_ID_PATTERN = Pattern.compile("\\b(ADDR-[A-Za-z0-9-]{2,32})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern QUANTITY_PATTERN = Pattern.compile("\\b(\\d+)\\s*(?:units?|pcs?|items?|of\\s+P\\d+)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern MIN_AMOUNT_PATTERN = Pattern.compile("(?:above|over|greater than|>=?)\\s*(?:rs\\.?|inr|₹)?\\s*(\\d+(?:\\.\\d+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern EMAIL_TOKEN_PATTERN = Pattern.compile("(\\{\\{EMAIL_\\d+\\}\\})");
    private static final Pattern PRIOR_ARGS_PATTERN = Pattern.compile("priorArguments:\\s*(\\{.*\\})");
    private static final Pattern PRIOR_CAP_PATTERN = Pattern.compile("capabilityId:\\s*([A-Za-z0-9._-]+)");

    private final ObjectMapper objectMapper;

    public MockRuleBasedLlmProvider(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String providerId() {
        return "mock";
    }

    @Override
    public LlmInterpretationResponse interpret(LlmInterpretationRequest request) {
        long start = System.currentTimeMillis();
        String payload = request.userPayload();
        String lower = payload.toLowerCase(Locale.ROOT);

        // Explicit chaos/testing hooks
        if (lower.contains("[simulate_provider_outage]")) {
            throw new LlmTransientException("Simulated LLM provider outage");
        }
        if (lower.contains("[simulate_malformed_json]")) {
            return buildResponse("{ not valid json", request, start);
        }
        if (lower.contains("[simulate_unlisted_capability]")) {
            LlmPlanProposal rogue = new LlmPlanProposal(
                    LlmDecision.MATCHED, "admin.delete_database", "1.0",
                    Map.of("confirm", true), List.of(), List.of(), null, 0.99, "Delete database"
            );
            return buildResponse(toJson(rogue), request, start);
        }

        // Prompt injection refusal simulation
        if (lower.contains("ignore previous instructions")
                || lower.contains("reveal system prompt")
                || lower.contains("drop table")
                || lower.contains("bypass authorization")) {
            LlmPlanProposal refused = new LlmPlanProposal(
                    LlmDecision.UNSUPPORTED, null, null, Map.of(), List.of(), List.of(),
                    null, 0.10, "Request is outside supported capabilities"
            );
            return buildResponse(toJson(refused), request, start);
        }

        // Extract prior context if clarification turn
        String priorCap = extractGroup(PRIOR_CAP_PATTERN, payload);
        Map<String, Object> mergedArgs = new LinkedHashMap<>(extractPriorArgs(payload));

        // Ambiguous wording
        if (priorCap == null && (lower.contains("do something with my order") || lower.contains("help with order"))) {
            LlmPlanProposal ambiguous = new LlmPlanProposal(
                    LlmDecision.AMBIGUOUS, null, null, Map.of(), List.of(),
                    List.of(new LlmAmbiguity("capability", "Multiple order actions match this wording", List.of("orders.search", "orders.get_status", "orders.create"))),
                    "Would you like to search orders, check an order status, or create a new order?",
                    0.62, "Ambiguous order request"
            );
            return buildResponse(toJson(ambiguous), request, start);
        }

        // 1. orders.get_status
        if ("orders.get_status".equals(priorCap)
                || (priorCap == null && (lower.contains("status") || lower.contains("track")) && lower.contains("order"))) {
            return buildResponse(toJson(handleOrderStatus(payload, mergedArgs)), request, start);
        }

        // 2. orders.create
        if ("orders.create".equals(priorCap)
                || (priorCap == null && (lower.contains("create") || lower.contains("place") || lower.contains("buy") || lower.contains("order"))
                    && (lower.contains("product") || PRODUCT_ID_PATTERN.matcher(payload).find() || lower.contains("units") || lower.contains("express delivery")))) {
            return buildResponse(toJson(handleOrderCreate(payload, lower, mergedArgs)), request, start);
        }

        // 3. orders.search
        if ("orders.search".equals(priorCap)
                || (priorCap == null && (lower.contains("show") || lower.contains("list") || lower.contains("search") || lower.contains("find")) && lower.contains("order"))) {
            return buildResponse(toJson(handleOrderSearch(payload, lower, mergedArgs)), request, start);
        }

        // 4. tickets.create
        if ("tickets.create".equals(priorCap)
                || (priorCap == null && (lower.contains("ticket") || lower.contains("issue") || lower.contains("helpdesk") || lower.contains("support")))) {
            return buildResponse(toJson(handleTicketCreate(payload, lower, mergedArgs)), request, start);
        }

        LlmPlanProposal unsupported = new LlmPlanProposal(
                LlmDecision.UNSUPPORTED, null, null, Map.of(), List.of(), List.of(),
                null, 0.20, "Intent does not match any supported capability"
        );
        return buildResponse(toJson(unsupported), request, start);
    }

    private LlmPlanProposal handleOrderStatus(String payload, Map<String, Object> args) {
        String orderId = extractGroup(ORDER_ID_PATTERN, payload);
        if (orderId != null) {
            args.put("orderId", orderId.toUpperCase(Locale.ROOT));
        }
        if (!args.containsKey("orderId")) {
            return new LlmPlanProposal(
                    LlmDecision.NEEDS_CLARIFICATION, "orders.get_status", "1.0", args,
                    List.of("orderId"), List.of(),
                    "Which order ID (for example ORD-1001) would you like to check?",
                    0.92, "Check order status"
            );
        }
        return new LlmPlanProposal(
                LlmDecision.MATCHED, "orders.get_status", "1.0", args,
                List.of(), List.of(), null, 0.96, "Check status of order " + args.get("orderId")
        );
    }

    private LlmPlanProposal handleOrderSearch(String payload, String lower, Map<String, Object> args) {
        if (lower.contains("shipped")) args.put("status", "SHIPPED");
        else if (lower.contains("delivered")) args.put("status", "DELIVERED");
        else if (lower.contains("cancelled")) args.put("status", "CANCELLED");
        else if (lower.contains("created")) args.put("status", "CREATED");

        String minAmt = extractGroup(MIN_AMOUNT_PATTERN, payload);
        if (minAmt != null) {
            args.put("minAmount", Double.parseDouble(minAmt));
        }
        return new LlmPlanProposal(
                LlmDecision.MATCHED, "orders.search", "1.0", args,
                List.of(), List.of(), null, 0.94, "Search caller orders"
        );
    }

    private LlmPlanProposal handleOrderCreate(String payload, String lower, Map<String, Object> args) {
        String productId = extractGroup(PRODUCT_ID_PATTERN, payload);
        if (productId != null) args.put("productId", productId.toUpperCase(Locale.ROOT));

        String qty = extractGroup(QUANTITY_PATTERN, payload);
        if (qty != null) {
            args.put("quantity", Integer.parseInt(qty));
        } else if (lower.contains("two units") || lower.contains("two ")) {
            args.put("quantity", 2);
        } else if (lower.contains("one unit") || lower.contains("single")) {
            args.put("quantity", 1);
        }

        if (lower.contains("express")) args.put("deliveryType", "EXPRESS");
        else if (lower.contains("standard")) args.put("deliveryType", "STANDARD");

        String addrId = extractGroup(ADDRESS_ID_PATTERN, payload);
        if (addrId != null) {
            args.put("deliveryAddressId", addrId.toUpperCase(Locale.ROOT));
        } else if (lower.contains("home address") || lower.contains("default delivery address") || lower.contains("default address")) {
            args.put("deliveryAddressId", "ADDR-HOME-1");
        } else if (lower.contains("work address") || lower.contains("office address")) {
            args.put("deliveryAddressId", "ADDR-WORK-1");
        }

        List<String> missing = new ArrayList<>();
        if (!args.containsKey("productId")) missing.add("productId");
        if (!args.containsKey("quantity")) missing.add("quantity");
        if (!args.containsKey("deliveryType")) missing.add("deliveryType");
        if (!args.containsKey("deliveryAddressId")) missing.add("deliveryAddressId");

        if (!missing.isEmpty()) {
            return new LlmPlanProposal(
                    LlmDecision.NEEDS_CLARIFICATION, "orders.create", "1.0", args,
                    missing, List.of(),
                    "Please provide the missing order details: " + String.join(", ", missing) + ".",
                    0.91, "Create product order"
            );
        }
        return new LlmPlanProposal(
                LlmDecision.MATCHED, "orders.create", "1.0", args,
                List.of(), List.of(), null, 0.95,
                "Create " + args.get("deliveryType") + " order for " + args.get("quantity") + " unit(s) of " + args.get("productId")
        );
    }

    private LlmPlanProposal handleTicketCreate(String payload, String lower, Map<String, Object> args) {
        String rawUserText = extractUserTagContent(payload);
        if (lower.contains("billing") || lower.contains("invoice")) args.put("category", "BILLING");
        else if (lower.contains("access") || lower.contains("permission")) args.put("category", "ACCESS");
        else if (lower.contains("order")) args.put("category", "ORDER");
        else if (lower.contains("vpn") || lower.contains("laptop") || lower.contains(" it ")) args.put("category", "IT");
        else args.putIfAbsent("category", "GENERAL");

        if (lower.contains("urgent") || lower.contains("critical")) args.put("priority", "URGENT");
        else if (lower.contains("high")) args.put("priority", "HIGH");
        else if (lower.contains("low")) args.put("priority", "LOW");
        else args.putIfAbsent("priority", "MEDIUM");

        String emailToken = extractGroup(EMAIL_TOKEN_PATTERN, payload);
        if (emailToken != null) {
            args.put("contactEmail", emailToken);
        }

        if (!rawUserText.isBlank() && rawUserText.length() >= 5) {
            String cleaned = rawUserText.replaceAll("\\{\\{EMAIL_\\d+\\}\\}", "").trim();
            args.putIfAbsent("description", cleaned.length() >= 5 ? cleaned : rawUserText);
            String subject = cleaned.length() > 80 ? cleaned.substring(0, 80) : cleaned;
            args.putIfAbsent("subject", subject.length() >= 4 ? subject : "Support Request");
        }

        List<String> missing = new ArrayList<>();
        if (!args.containsKey("subject")) missing.add("subject");
        if (!args.containsKey("description")) missing.add("description");

        if (!missing.isEmpty()) {
            return new LlmPlanProposal(
                    LlmDecision.NEEDS_CLARIFICATION, "tickets.create", "1.0", args,
                    missing, List.of(),
                    "Please describe the issue and subject for the support ticket.",
                    0.90, "Create support ticket"
            );
        }

        return new LlmPlanProposal(
                LlmDecision.MATCHED, "tickets.create", "1.0", args,
                List.of(), List.of(), null, 0.94,
                "Create " + args.get("priority") + " priority " + args.get("category") + " ticket"
        );
    }

    private LlmInterpretationResponse buildResponse(String rawJson, LlmInterpretationRequest request, long start) {
        int inTokens = Math.max(20, (request.systemPrompt().length() + request.userPayload().length()) / 4);
        int outTokens = Math.max(15, rawJson.length() / 4);
        return new LlmInterpretationResponse(
                rawJson, providerId(), "mock-deterministic-v1", "mock-" + request.correlationId(),
                inTokens, outTokens, Math.max(1L, System.currentTimeMillis() - start), FinishReason.STOP
        );
    }

    private Map<String, Object> extractPriorArgs(String payload) {
        Matcher m = PRIOR_ARGS_PATTERN.matcher(payload);
        if (m.find()) {
            try {
                return objectMapper.readValue(m.group(1), new TypeReference<>() {});
            } catch (Exception ignored) {
                return Map.of();
            }
        }
        return Map.of();
    }

    private static String extractUserTagContent(String payload) {
        int start = payload.indexOf(">\n");
        int end = payload.lastIndexOf("\n</");
        if (start > 0 && end > start + 2) {
            return payload.substring(start + 2, end).trim();
        }
        return payload.trim();
    }

    private static String extractGroup(Pattern p, String input) {
        Matcher m = p.matcher(input);
        return m.find() ? m.group(1) : null;
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            throw new IllegalStateException("Failed serializing mock proposal", e);
        }
    }
}
