package com.example.nlapi.llm;

import com.example.nlapi.config.NlApiProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class PromptRegistry {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final String promptVersion;
    private final String systemTemplate;
    private final String repairTemplate;
    private final String envelopeSchemaJson;
    private final String promptChecksum;
    private final ObjectMapper objectMapper;

    public PromptRegistry(NlApiProperties properties, ObjectMapper objectMapper) {
        this.promptVersion = properties.llm().promptVersion();
        this.objectMapper = objectMapper;
        this.systemTemplate = readResource("prompts/" + promptVersion + "/system-interpret.txt");
        this.repairTemplate = readResource("prompts/" + promptVersion + "/repair-json.txt");
        this.envelopeSchemaJson = readResource("prompts/" + promptVersion + "/plan-envelope.schema.json");
        this.promptChecksum = sha256(systemTemplate + "\n" + envelopeSchemaJson);
    }

    public String promptVersion() {
        return promptVersion;
    }

    public String promptChecksum() {
        return promptChecksum;
    }

    public String envelopeSchemaJson() {
        return envelopeSchemaJson;
    }

    public String buildSystemPrompt(List<PromptCapabilitySummary> allowedCapabilities) {
        StringBuilder sb = new StringBuilder(systemTemplate);
        sb.append("\n\nREQUIRED OUTPUT ENVELOPE JSON SCHEMA:\n").append(envelopeSchemaJson);
        sb.append("\n\nALLOWED CAPABILITIES (SELECT ONLY FROM THIS LIST):\n");
        if (allowedCapabilities.isEmpty()) {
            sb.append("(NONE — you MUST return decision=UNSUPPORTED)\n");
        } else {
            for (PromptCapabilitySummary cap : allowedCapabilities) {
                sb.append("- capabilityId: ").append(cap.id())
                        .append(" | version: ").append(cap.version())
                        .append("\n  description: ").append(cap.description())
                        .append("\n  inputSchema: ").append(cap.inputSchemaJson().replaceAll("\\s+", " "));
                if (cap.examples() != null && !cap.examples().isEmpty()) {
                    sb.append("\n  examples: ").append(toCompactJson(cap.examples()));
                }
                sb.append("\n");
            }
        }
        return sb.toString();
    }

    public String buildInitialUserPayload(String locale, String sanitizedIntent) {
        String nonce = randomNonce();
        String tag = "user_intent_" + nonce;
        String safe = escapeTag(sanitizedIntent, tag);
        return "Locale: " + locale + "\n<" + tag + ">\n" + safe + "\n</" + tag + ">";
    }

    public String buildClarificationUserPayload(String locale,
                                                String priorCapabilityId,
                                                String priorCapabilityVersion,
                                                Map<String, Object> priorSanitizedArgs,
                                                List<String> priorMissingFields,
                                                String sanitizedAnswer) {
        String nonce = randomNonce();
        String tag = "clarification_answer_" + nonce;
        String safeAnswer = escapeTag(sanitizedAnswer, tag);
        return "Locale: " + locale
                + "\nPRIOR_CONTEXT (keep existing extracted fields unless user explicitly corrects them):"
                + "\n  capabilityId: " + priorCapabilityId
                + "\n  capabilityVersion: " + priorCapabilityVersion
                + "\n  priorArguments: " + toCompactJson(priorSanitizedArgs)
                + "\n  priorMissingFields: " + toCompactJson(priorMissingFields)
                + "\n<" + tag + ">\n" + safeAnswer + "\n</" + tag + ">";
    }

    public String buildRepairPayload(String originalUserPayload, String invalidJson, List<String> validationErrors) {
        String errorsText = String.join("\n- ", validationErrors);
        return originalUserPayload
                + "\n\nPREVIOUS_INVALID_OUTPUT:\n" + invalidJson
                + "\n\n" + repairTemplate.replace("{{VALIDATION_ERRORS}}", "- " + errorsText);
    }

    private String toCompactJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }

    private static String escapeTag(String text, String tag) {
        if (text == null) return "";
        return text.replace("</" + tag + ">", "[ESCAPED_TAG]");
    }

    private static String randomNonce() {
        byte[] bytes = new byte[4];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private static String readResource(String path) {
        try {
            ClassPathResource resource = new ClassPathResource(path);
            return new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Missing prompt resource: " + path, e);
        }
    }

    private static String sha256(String content) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
