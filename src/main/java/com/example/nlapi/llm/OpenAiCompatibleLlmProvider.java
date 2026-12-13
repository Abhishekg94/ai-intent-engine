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
 * OpenAI-compatible Chat Completions adapter (works with OpenAI, Azure OpenAI, vLLM, Groq, Ollama, etc.).
 */
@Component("openaiLlmProvider")
public class OpenAiCompatibleLlmProvider implements LlmProvider {

    private final NlApiProperties properties;
    private final ObjectMapper objectMapper;

    public OpenAiCompatibleLlmProvider(NlApiProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public String providerId() {
        return "openai";
    }

    @Override
    public LlmInterpretationResponse interpret(LlmInterpretationRequest request) {
        String apiKey = properties.llm().apiKey();
        if (apiKey == null || apiKey.isBlank()) {
            throw new LlmNonRetryableException("NLAPI_LLM_API_KEY is not configured for provider 'openai'");
        }

        long start = System.currentTimeMillis();
        RestClient client = buildClient(request.timeout());

        Map<String, Object> body = Map.of(
                "model", request.modelId(),
                "temperature", request.temperature(),
                "max_tokens", request.maxOutputTokens(),
                "response_format", Map.of("type", "json_object"),
                "messages", List.of(
                        Map.of("role", "system", "content", request.systemPrompt()),
                        Map.of("role", "user", "content", request.userPayload())
                )
        );

        try {
            String responseText = client.post()
                    .uri("/chat/completions")
                    .header("Authorization", "Bearer " + apiKey)
                    .header("X-Correlation-ID", request.correlationId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);

            long latency = System.currentTimeMillis() - start;
            JsonNode root = objectMapper.readTree(responseText);
            JsonNode choice = root.path("choices").path(0);
            String content = choice.path("message").path("content").asText("");
            String finishRaw = choice.path("finish_reason").asText("stop");
            int promptTokens = root.path("usage").path("prompt_tokens").asInt(0);
            int completionTokens = root.path("usage").path("completion_tokens").asInt(0);
            String reqId = root.path("id").asText("openai-" + request.correlationId());

            return new LlmInterpretationResponse(
                    stripMarkdownFences(content),
                    providerId(),
                    root.path("model").asText(request.modelId()),
                    reqId,
                    promptTokens,
                    completionTokens,
                    latency,
                    mapFinishReason(finishRaw)
            );
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().value() == 429) {
                throw new LlmTransientException("OpenAI rate limit (429)", e);
            }
            throw new LlmNonRetryableException("OpenAI client error (" + e.getStatusCode().value() + ")", e);
        } catch (HttpServerErrorException | ResourceAccessException e) {
            throw new LlmTransientException("OpenAI upstream/network error", e);
        } catch (LlmNonRetryableException | LlmTransientException e) {
            throw e;
        } catch (Exception e) {
            throw new LlmTransientException("Failed parsing OpenAI response", e);
        }
    }

    private RestClient buildClient(Duration timeout) {
        Duration effective = timeout != null ? timeout : Duration.ofSeconds(8);
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(effective);
        return RestClient.builder()
                .baseUrl(properties.llm().baseUrl())
                .requestFactory(factory)
                .build();
    }

    private static FinishReason mapFinishReason(String raw) {
        return switch (raw == null ? "" : raw.toLowerCase()) {
            case "stop" -> FinishReason.STOP;
            case "length" -> FinishReason.LENGTH;
            case "content_filter" -> FinishReason.CONTENT_FILTER;
            default -> FinishReason.ERROR;
        };
    }

    static String stripMarkdownFences(String content) {
        if (content == null) return "";
        String trimmed = content.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }
}
