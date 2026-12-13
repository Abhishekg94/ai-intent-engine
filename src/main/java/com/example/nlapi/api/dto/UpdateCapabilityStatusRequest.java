package com.example.nlapi.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record UpdateCapabilityStatusRequest(
        @NotBlank
        @Pattern(regexp = "DRAFT|ACTIVE|DEPRECATED|DISABLED", message = "status must be one of DRAFT, ACTIVE, DEPRECATED, DISABLED")
        String runtimeStatus
) {}
