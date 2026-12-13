package com.example.nlapi.llm;

import java.util.List;

public record LlmAmbiguity(
        String field,
        String reason,
        List<String> candidates
) {}
