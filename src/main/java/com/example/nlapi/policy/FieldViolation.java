package com.example.nlapi.policy;

public record FieldViolation(
        String field,
        String code,
        String message
) {}
