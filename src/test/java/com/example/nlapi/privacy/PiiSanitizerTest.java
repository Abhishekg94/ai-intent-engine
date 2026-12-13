package com.example.nlapi.privacy;

import com.example.nlapi.config.NlApiProperties;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PiiSanitizerTest {

    private PiiSanitizer sanitizer;

    @BeforeEach
    void setUp() {
        NlApiProperties props = new NlApiProperties(null, null, null, null, null);
        sanitizer = new PiiSanitizer(new InMemoryTokenVault(props));
    }

    @Test
    void shouldPseudonymizeAndDetokenizeEmailAndPhone() {
        String raw = "Raise a billing ticket and contact alice@example.com or +91 9876543210 about order ORD-1001";
        PiiSanitizer.SanitizationResult result = sanitizer.sanitize("req-1", raw);

        assertThat(result.tokensCreated()).isEqualTo(2);
        assertThat(result.sanitizedText())
                .doesNotContain("alice@example.com")
                .doesNotContain("9876543210")
                .contains("{{EMAIL_1}}")
                .contains("{{PHONE_2}}")
                .contains("ORD-1001");

        Map<String, Object> detokenized = sanitizer.detokenize("req-1", Map.of(
                "contactEmail", "{{EMAIL_1}}",
                "description", "Call {{PHONE_2}}"
        ));
        assertThat(detokenized.get("contactEmail")).isEqualTo("alice@example.com");
        assertThat(detokenized.get("description")).isEqualTo("Call +91 9876543210");

        sanitizer.purge("req-1");
        assertThat(sanitizer.detokenize("req-1", Map.of("contactEmail", "{{EMAIL_1}}")).get("contactEmail"))
                .isEqualTo("{{EMAIL_1}}");
    }

    @Test
    void shouldHardRejectProhibitedSecretsBeforeLlm() {
        assertThatThrownBy(() -> sanitizer.sanitize("req-2", "Use my card 4111-1111-1111-1111 to pay"))
                .isInstanceOf(SecretDetectedException.class);

        assertThatThrownBy(() -> sanitizer.sanitize("req-3", "My key is sk-1234567890abcdefghijklmnop"))
                .isInstanceOf(SecretDetectedException.class);

        assertThatThrownBy(() -> sanitizer.sanitize("req-4", "Reset account with password=SuperSecret123"))
                .isInstanceOf(SecretDetectedException.class);
    }
}
