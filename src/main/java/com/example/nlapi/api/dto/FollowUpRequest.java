package com.example.nlapi.api.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Map;

public record FollowUpRequest(
        @NotNull(message = "responseType is required")
        ResponseType responseType,

        @Size(max = 1000, message = "value must be at most 1000 characters")
        String value,

        Map<String, Object> structuredSelection,

        @Size(max = 128)
        String confirmationToken,

        @Size(max = 200)
        String reason
) {
    public enum ResponseType {
        CLARIFICATION,
        CONFIRM,
        CANCEL
    }
}
