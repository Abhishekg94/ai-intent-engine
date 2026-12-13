package com.example.nlapi.llm;

import com.example.nlapi.config.NlApiProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Google Gemini REST generateContent adapter with JSON output enforcement.
 */
@Component("geminiLlmProvider")
public class GeminiLlmProvider implements LlmProvider {

    private final NlApiProperties properties;
    private final ObjectMapper objectMapper;

    public GeminiLlmProvider(NlApiProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public String providerId() {
        return "gemini";
    }

    @Override
    public LlmInterpretationResponse interpret(LlmInterpretationRequest request) {
        String apiKey = properties.llm().apiKey();
        if (apiKey == null || apiKey.isBlank()) {
            throw new LlmNonRetryableException("NLAPI_LLM_API_KEY is not configured for provider 'gemini'");
        }

        long start = System.currentTimeMillis();
        Duration effective = request.timeout() != null ? request.timeout() : Duration.ofSeconds(8);
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(effective);

        String baseUrl = properties.llm().baseUrl();
        RestClient client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();

        Map<String, Object> body = Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", request.systemPrompt()))),
                "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", request.userPayload())))),
                "generationConfig", Map.of(
                        "temperature", request.temperature(),
                        "maxOutputTokens", request.maxOutputTokens(),
                        "responseMimeType", "application/json"
                )
        );

        try {
            String responseText = client.post()
                    .uri("/models/{model}:generateContent", request.modelId())
                    .header("x-goog-api-key", apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            long latency = System.currentTimeMillis() - start;
            JsonNode root = objectMapper.readTree(responseText);
            JsonNode candidate = root.path("candidates").path(0);
            String content = candidate.path("content").path("parts").path(0).path("text").asText("");
            String finishRaw = candidate.path("finishReason").asText("STOP");
            int promptTokens = root.path("usageMetadata").path("promptTokenCount").asInt(0);
            int completionTokens = root.path("usageMetadata").path("candidatesTokenCount").asInt(0);

            return new LlmInterpretationResponse(
                    OpenAiCompatibleLlmProvider.stripMarkdownFences(content),
                    providerId(),
                    request.modelId(),
                    "gemini-" + request.correlationId(),
                    promptTokens,
                    completionTokens,
                    latency,
                    mapFinishReason(finishRaw)
            );
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().value() == 429) {
                throw new LlmTransientException("Gemini rate limit (429)", e);
            }
            throw new LlmNonRetryableException("Gemini client error (" + e.getStatusCode().value() + ")", e);
        } catch (HttpServerErrorException | ResourceAccessException e) {
            throw new LlmTransientException("Gemini upstream/network error", e);
        } catch (Exception e) {
            throw new LlmTransientException("Failed parsing Gemini response", e);
        }
    }

    private static FinishReason mapFinishReason(String raw) {
        return switch (raw == null ? "" : raw.toUpperCase()) {
            case "STOP" -> FinishReason.STOP;
            case "MAX_TOKENS" -> FinishReason.LENGTH;
            case "SAFETY", "RECITATION" -> FinishReason.CONTENT_FILTER;
            default -> FinishReason.ERROR;
        };
    }
}
