package com.example.nlapi.policy;

import com.example.nlapi.catalog.CapabilityDescriptor;
import java.util.List;
import java.util.Map;

public sealed interface ValidationOutcome {

    record Ready(
            CapabilityDescriptor capability,
            Map<String, Object> normalizedArguments,
            String summary
    ) implements ValidationOutcome {}

    record AwaitingInput(
            CapabilityDescriptor capability,
            String question,
            List<String> requiredFields,
            List<String> options,
            String summary
    ) implements ValidationOutcome {}

    record AwaitingConfirmation(
            CapabilityDescriptor capability,
            Map<String, Object> normalizedArguments,
            PreconditionSnapshot preconditionSnapshot,
            String summary
    ) implements ValidationOutcome {}

    record Rejected(
            NlErrorCode errorCode,
            String detail,
            List<FieldViolation> violations
    ) implements ValidationOutcome {}
}
