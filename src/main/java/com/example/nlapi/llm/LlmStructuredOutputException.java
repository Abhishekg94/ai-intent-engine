package com.example.nlapi.llm;

public class LlmStructuredOutputException extends RuntimeException {
    public LlmStructuredOutputException(String message) {
        super(message);
    }

    public LlmStructuredOutputException(String message, Throwable cause) {
        super(message, cause);
    }
}
