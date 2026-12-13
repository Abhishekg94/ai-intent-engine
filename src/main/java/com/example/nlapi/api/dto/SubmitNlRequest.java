package com.example.nlapi.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;

public record SubmitNlRequest(
        @NotBlank(message = "intent is required")
        @Size(min = 3, max = 2000, message = "intent must be between 3 and 2000 characters")
        String intent,

        @Size(max = 16, message = "locale must be at most 16 characters")
        String locale,

        RequestContextDto context,

        Map<String, String> clientMetadata
) {
    public String effectiveLocale() {
        return (locale != null && !locale.isBlank()) ? locale.trim() : "en-US";
    }

    public record RequestContextDto(
            @Size(max = 64) String conversationId,
            @Size(max = 36) String priorRequestId
    ) {}
}
