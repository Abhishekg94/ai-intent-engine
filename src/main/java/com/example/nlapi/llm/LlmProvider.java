package com.example.nlapi.llm;

public interface LlmProvider {
    String providerId();
    LlmInterpretationResponse interpret(LlmInterpretationRequest request);
}
