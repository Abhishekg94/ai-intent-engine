package com.example.nlapi.llm;

import java.util.List;
import java.util.Map;

public record LlmPlanProposal(
        LlmDecision decision,
        String capabilityId,
        String capabilityVersion,
        Map<String, Object> arguments,
        List<String> missingFields,
        List<LlmAmbiguity> ambiguities,
        String clarificationQuestion,
        double confidence,
        String summary
) {
    public LlmPlanProposal {
        arguments = arguments != null ? arguments : Map.of();
        missingFields = missingFields != null ? missingFields : List.of();
        ambiguities = ambiguities != null ? ambiguities : List.of();
        summary = summary != null ? summary : "";
    }
}
