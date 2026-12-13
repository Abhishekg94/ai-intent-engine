package com.example.nlapi.llm;

import java.util.List;
import java.util.Map;

public record PromptCapabilitySummary(
        String id,
        String version,
        String description,
        String inputSchemaJson,
        List<Example> examples
) {
    public record Example(String intent, Map<String, Object> arguments) {}
}
