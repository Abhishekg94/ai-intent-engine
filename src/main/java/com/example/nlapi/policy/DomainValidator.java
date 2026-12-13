package com.example.nlapi.policy;

import com.example.nlapi.security.CallerContext;
import java.util.List;
import java.util.Map;

public interface DomainValidator {
    String supportedCapabilityId();

    DomainValidationResult validateAndCapturePreconditions(CallerContext caller, Map<String, Object> normalizedArguments);

    default boolean verifyPrecondition(CallerContext caller, Map<String, Object> normalizedArguments, String expectedHash) {
        if (expectedHash == null) {
            return true;
        }
        DomainValidationResult current = validateAndCapturePreconditions(caller, normalizedArguments);
        return current.valid()
                && current.preconditionSnapshot() != null
                && expectedHash.equals(current.preconditionSnapshot().hash());
    }

    record DomainValidationResult(
            boolean valid,
            List<FieldViolation> violations,
            PreconditionSnapshot preconditionSnapshot
    ) {
        public static DomainValidationResult ok(PreconditionSnapshot snapshot) {
            return new DomainValidationResult(true, List.of(), snapshot);
        }

        public static DomainValidationResult fail(List<FieldViolation> violations) {
            return new DomainValidationResult(false, violations, null);
        }
    }
}
