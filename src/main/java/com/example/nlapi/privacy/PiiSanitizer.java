package com.example.nlapi.privacy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Two-tier PII & Secret Sanitizer (TPRD-001 §6.4):
 * - Class A (Prohibited Secrets): PANs, CVV, API keys, JWTs, passwords -> hard rejected before LLM call.
 * - Class B (Extractable PII): Email & phone -> reversible per-request pseudonymization ({{EMAIL_1}}, {{PHONE_1}}).
 */
@Service
public class PiiSanitizer {

    private static final Pattern API_KEY_PATTERN = Pattern.compile("(?:sk-[A-Za-z0-9]{20,}|AIza[0-9A-Za-z_-]{20,}|eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,})");
    private static final Pattern PASSWORD_PATTERN = Pattern.compile("(?i)(?:password|passwd|cvv|cvc)\\s*[:=]\\s*\\S+");
    private static final Pattern CARD_CANDIDATE = Pattern.compile("\\b(?:\\d[ -]*?){13,19}\\b");

    private static final Pattern EMAIL_PATTERN = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE_PATTERN = Pattern.compile("(?<!\\w)(?:\\+\\d{1,3}[\\s-]?)?(?:\\d{10}|\\d{3}[\\s-]\\d{3}[\\s-]\\d{4})(?!\\w)");

    private final TokenVault tokenVault;

    public PiiSanitizer(TokenVault tokenVault) {
        this.tokenVault = tokenVault;
    }

    public SanitizationResult sanitize(String requestId, String rawInput) {
        if (rawInput == null) {
            return new SanitizationResult("", 0);
        }
        String normalized = rawInput.replaceAll("[\\p{Cntrl}&&[^\n\t]]", "").trim();

        // Class A: Prohibited secrets - never sent to LLM
        if (API_KEY_PATTERN.matcher(normalized).find()) {
            throw new SecretDetectedException("API_KEY_OR_TOKEN", "Input contains a credential or token that is not permitted.");
        }
        if (PASSWORD_PATTERN.matcher(normalized).find()) {
            throw new SecretDetectedException("SECRET_CREDENTIAL", "Input contains sensitive credential fields (password/CVV) that are not permitted.");
        }
        Matcher cardMatcher = CARD_CANDIDATE.matcher(normalized);
        while (cardMatcher.find()) {
            String digits = cardMatcher.group().replaceAll("\\D", "");
            if (digits.length() >= 13 && digits.length() <= 19 && isValidLuhn(digits)) {
                throw new SecretDetectedException("PAYMENT_CARD_PAN", "Payment card numbers are not permitted in natural-language requests.");
            }
        }

        // Class B: Reversible pseudonymization for extractable PII
        int existingCount = tokenVault.getAll(requestId).size();
        int tokensCreated = 0;

        TokenizeOutcome emailOutcome = replaceWithTokens(requestId, normalized, EMAIL_PATTERN, "EMAIL", existingCount);
        tokensCreated += emailOutcome.count();

        TokenizeOutcome phoneOutcome = replaceWithTokens(requestId, emailOutcome.text(), PHONE_PATTERN, "PHONE", existingCount + tokensCreated);
        tokensCreated += phoneOutcome.count();

        return new SanitizationResult(phoneOutcome.text(), tokensCreated);
    }

    public Map<String, Object> detokenize(String requestId, Map<String, Object> arguments) {
        if (arguments == null || arguments.isEmpty()) {
            return Map.of();
        }
        Map<String, String> vault = tokenVault.getAll(requestId);
        if (vault.isEmpty()) {
            return arguments;
        }
        return detokenizeMap(arguments, vault);
    }

    public void purge(String requestId) {
        tokenVault.purge(requestId);
    }

    private TokenizeOutcome replaceWithTokens(String requestId, String input, Pattern pattern, String label, int offset) {
        Matcher matcher = pattern.matcher(input);
        StringBuilder sb = new StringBuilder();
        int idx = offset;
        int created = 0;
        while (matcher.find()) {
            idx++;
            created++;
            String placeholder = "{{" + label + "_" + idx + "}}";
            tokenVault.put(requestId, placeholder, matcher.group());
            matcher.appendReplacement(sb, Matcher.quoteReplacement(placeholder));
        }
        matcher.appendTail(sb);
        return new TokenizeOutcome(sb.toString(), created);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> detokenizeMap(Map<String, Object> map, Map<String, String> vault) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            out.put(entry.getKey(), detokenizeValue(entry.getValue(), vault));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Object detokenizeValue(Object value, Map<String, String> vault) {
        if (value instanceof String s) {
            String replaced = s;
            for (Map.Entry<String, String> e : vault.entrySet()) {
                replaced = replaced.replace(e.getKey(), e.getValue());
            }
            return replaced;
        }
        if (value instanceof Map<?, ?> m) {
            return detokenizeMap((Map<String, Object>) m, vault);
        }
        if (value instanceof List<?> list) {
            List<Object> out = new ArrayList<>(list.size());
            for (Object item : list) {
                out.add(detokenizeValue(item, vault));
            }
            return out;
        }
        return value;
    }

    private static boolean isValidLuhn(String digits) {
        int sum = 0;
        boolean alternate = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int n = digits.charAt(i) - '0';
            if (alternate) {
                n *= 2;
                if (n > 9) n -= 9;
            }
            sum += n;
            alternate = !alternate;
        }
        return sum % 10 == 0;
    }

    public record SanitizationResult(String sanitizedText, int tokensCreated) {}
    private record TokenizeOutcome(String text, int count) {}
}
