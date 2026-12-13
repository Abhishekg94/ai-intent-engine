package com.example.nlapi.llm;

public class LlmTransientException extends RuntimeException {
    public LlmTransientException(String message) {
        super(message);
    }

    public LlmTransientException(String message, Throwable cause) {
        super(message, cause);
    }
}
