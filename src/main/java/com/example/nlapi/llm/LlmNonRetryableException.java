package com.example.nlapi.llm;

public class LlmNonRetryableException extends RuntimeException {
    public LlmNonRetryableException(String message) {
        super(message);
    }

    public LlmNonRetryableException(String message, Throwable cause) {
        super(message, cause);
    }
}
