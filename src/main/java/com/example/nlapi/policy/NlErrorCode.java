package com.example.nlapi.policy;

import org.springframework.http.HttpStatus;

public enum NlErrorCode {
    NL_001("NL-001", "INTENT_NOT_SUPPORTED", HttpStatus.UNPROCESSABLE_ENTITY, false),
    NL_002("NL-002", "INTENT_AMBIGUOUS", HttpStatus.UNPROCESSABLE_ENTITY, false),
    NL_003("NL-003", "REQUIRED_FIELD_MISSING", HttpStatus.UNPROCESSABLE_ENTITY, false),
    NL_004("NL-004", "STRUCTURED_OUTPUT_INVALID", HttpStatus.BAD_GATEWAY, true),
    NL_005("NL-005", "SCHEMA_VALIDATION_FAILED", HttpStatus.UNPROCESSABLE_ENTITY, false),
    NL_006("NL-006", "NOT_AUTHORIZED", HttpStatus.FORBIDDEN, false),
    NL_007("NL-007", "CONFIRMATION_INVALID", HttpStatus.CONFLICT, false),
    NL_008("NL-008", "IDEMPOTENCY_CONFLICT", HttpStatus.CONFLICT, false),
    NL_009("NL-009", "LLM_PROVIDER_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, true),
    NL_010("NL-010", "DOWNSTREAM_FAILURE", HttpStatus.BAD_GATEWAY, false),
    NL_011("NL-011", "REQUEST_EXPIRED", HttpStatus.CONFLICT, false),
    NL_012("NL-012", "STATE_CHANGED", HttpStatus.CONFLICT, false),
    NL_013("NL-013", "MAX_TURNS_EXCEEDED", HttpStatus.UNPROCESSABLE_ENTITY, false),
    NL_014("NL-014", "QUOTA_EXCEEDED", HttpStatus.TOO_MANY_REQUESTS, true);

    private final String code;
    private final String title;
    private final HttpStatus httpStatus;
    private final boolean retryable;

    NlErrorCode(String code, String title, HttpStatus httpStatus, boolean retryable) {
        this.code = code;
        this.title = title;
        this.httpStatus = httpStatus;
        this.retryable = retryable;
    }

    public String code() { return code; }
    public String title() { return title; }
    public HttpStatus httpStatus() { return httpStatus; }
    public boolean retryable() { return retryable; }
}
