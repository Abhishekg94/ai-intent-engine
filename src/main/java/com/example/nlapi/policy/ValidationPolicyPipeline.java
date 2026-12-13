package com.example.nlapi.policy;

import com.example.nlapi.catalog.CapabilityDescriptor;
import com.example.nlapi.catalog.CapabilityRegistry;
import com.example.nlapi.llm.LlmAmbiguity;
import com.example.nlapi.llm.LlmDecision;
import com.example.nlapi.llm.LlmPlanProposal;
import com.example.nlapi.persistence.ConfirmationMode;
import com.example.nlapi.persistence.RuntimeStatus;
import com.example.nlapi.privacy.PiiSanitizer;
import com.example.nlapi.security.CallerContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Deterministic 5-Stage Validation & Policy Engine (TPRD-001 §7.3):
 *  Stage 1: Allowlist Catalog & Capability AuthZ Gate
 *  Stage 2: Pre-Clarification Resource-Level AuthZ (anti-BOLA/IDOR)
 *  Stage 3: Completeness, Ambiguity & Confidence Gate
 *  Stage 4: Detokenization & JSON Schema Draft 2020-12 Validation
 *  Stage 5: Domain Invariants, Confirmation Policy & Precondition Snapshot
 */
@Service
public class ValidationPolicyPipeline {

    private final CapabilityRegistry capabilityRegistry;
    private final ResourceAuthorizer resourceAuthorizer;
    private final JsonSchemaArgumentValidator jsonSchemaValidator;
    private final PiiSanitizer piiSanitizer;
    private final Map<String, DomainValidator> domainValidators;

    public ValidationPolicyPipeline(CapabilityRegistry capabilityRegistry,
                                    ResourceAuthorizer resourceAuthorizer,
                                    JsonSchemaArgumentValidator jsonSchemaValidator,
                                    PiiSanitizer piiSanitizer,
                                    List<DomainValidator> validators) {
        this.capabilityRegistry = capabilityRegistry;
        this.resourceAuthorizer = resourceAuthorizer;
        this.jsonSchemaValidator = jsonSchemaValidator;
        this.piiSanitizer = piiSanitizer;
        this.domainValidators = validators.stream()
                .collect(Collectors.toMap(DomainValidator::supportedCapabilityId, v -> v));
    }

    public ValidationOutcome evaluate(String requestId,
                                      CallerContext caller,
                                      LlmPlanProposal proposal,
                                      int turnCount,
                                      int maxTurns,
                                      boolean forceConfirmationEscalation) {
        // Handle explicit UNSUPPORTED or AMBIGUOUS without a chosen capability
        if (proposal.decision() == LlmDecision.UNSUPPORTED) {
            return new ValidationOutcome.Rejected(
                    NlErrorCode.NL_001,
                    "The requested intent is not supported by any available capability.",
                    List.of()
            );
        }

        if (proposal.decision() == LlmDecision.AMBIGUOUS && (proposal.capabilityId() == null || proposal.capabilityId().isBlank())) {
            if (turnCount >= maxTurns) {
                return new ValidationOutcome.Rejected(
                        NlErrorCode.NL_013,
                        "Maximum clarification turns reached without resolving ambiguity.",
                        List.of()
                );
            }
            List<String> options = proposal.ambiguities().stream()
                    .flatMap(a -> a.candidates().stream())
                    .distinct()
                    .toList();
            String question = proposal.clarificationQuestion() != null && !proposal.clarificationQuestion().isBlank()
                    ? proposal.clarificationQuestion()
                    : "Multiple operations match your request. Please clarify which action you want to perform.";
            return new ValidationOutcome.AwaitingInput(null, question, List.of(), options, proposal.summary());
        }

        // STAGE 1: Allowlist Catalog & Capability AuthZ Gate
        if (proposal.capabilityId() == null || proposal.capabilityId().isBlank()) {
            return new ValidationOutcome.Rejected(NlErrorCode.NL_001, "No supported capability could be resolved.", List.of());
        }

        Optional<CapabilityDescriptor> capOpt = (proposal.capabilityVersion() != null && !proposal.capabilityVersion().isBlank())
                ? capabilityRegistry.findByIdAndVersion(proposal.capabilityId(), proposal.capabilityVersion())
                : capabilityRegistry.findLatestActive(proposal.capabilityId());

        if (capOpt.isEmpty() || capOpt.get().runtimeStatus() != RuntimeStatus.ACTIVE) {
            return new ValidationOutcome.Rejected(
                    NlErrorCode.NL_001,
                    "Capability '" + proposal.capabilityId() + "' is not published or currently disabled.",
                    List.of()
            );
        }
        CapabilityDescriptor capability = capOpt.get();

        if (!caller.scopes().containsAll(capability.requiredScopes())) {
            return new ValidationOutcome.Rejected(
                    NlErrorCode.NL_006,
                    "Caller is not authorized to invoke this capability.",
                    List.of()
            );
        }

        // Detokenize arguments in memory for deterministic resource AuthZ & schema checks
        Map<String, Object> detokenizedArgs = piiSanitizer.detokenize(requestId, proposal.arguments());

        // STAGE 2: Pre-Clarification Resource-Level AuthZ (prevents BOLA/IDOR existence oracle!)
        ResourceAuthorizer.AuthzDecision resourceDecision =
                resourceAuthorizer.authorize(caller, capability.id(), detokenizedArgs);
        if (!resourceDecision.allowed()) {
            return new ValidationOutcome.Rejected(
                    NlErrorCode.NL_006,
                    "Caller is not authorized to access the requested resource.",
                    List.of()
            );
        }

        // STAGE 3: Completeness, Ambiguity & Confidence Gate
        if (proposal.confidence() < capability.clarifyThreshold()) {
            return new ValidationOutcome.Rejected(
                    NlErrorCode.NL_001,
                    "Intent confidence is too low to safely map to a supported capability.",
                    List.of()
            );
        }

        boolean hasMissing = !proposal.missingFields().isEmpty();
        boolean hasAmbiguity = !proposal.ambiguities().isEmpty();
        boolean needsConfidenceClarification = proposal.confidence() < capability.autoProceedThreshold();

        if (proposal.decision() == LlmDecision.NEEDS_CLARIFICATION || hasMissing || hasAmbiguity || needsConfidenceClarification) {
            if (turnCount >= maxTurns) {
                return new ValidationOutcome.Rejected(
                        NlErrorCode.NL_013,
                        "Maximum clarification turns (" + maxTurns + ") exceeded.",
                        List.of()
                );
            }
            List<String> options = new ArrayList<>();
            for (LlmAmbiguity amb : proposal.ambiguities()) {
                options.addAll(amb.candidates());
            }
            String question = proposal.clarificationQuestion() != null && !proposal.clarificationQuestion().isBlank()
                    ? proposal.clarificationQuestion()
                    : (hasMissing
                        ? "Please provide the required field(s): " + String.join(", ", proposal.missingFields()) + "."
                        : "Could you confirm or clarify the details of your request?");
            return new ValidationOutcome.AwaitingInput(capability, question, proposal.missingFields(), options, proposal.summary());
        }

        // STAGE 4: Strict JSON Schema Draft 2020-12 Validation
        List<FieldViolation> schemaViolations = jsonSchemaValidator.validate(capability, detokenizedArgs);
        if (!schemaViolations.isEmpty()) {
            return new ValidationOutcome.Rejected(
                    NlErrorCode.NL_005,
                    "Extracted parameters failed strict schema validation.",
                    schemaViolations
            );
        }

        // STAGE 5: Domain Invariants, Precondition Snapshot & Confirmation Policy
        PreconditionSnapshot snapshot = null;
        DomainValidator domainValidator = domainValidators.get(capability.id());
        if (domainValidator != null) {
            DomainValidator.DomainValidationResult domainResult =
                    domainValidator.validateAndCapturePreconditions(caller, detokenizedArgs);
            if (!domainResult.valid()) {
                return new ValidationOutcome.Rejected(
                        NlErrorCode.NL_005,
                        "Request violated deterministic business rules.",
                        domainResult.violations()
                );
            }
            snapshot = domainResult.preconditionSnapshot();
        }

        boolean requiresConfirmation = forceConfirmationEscalation
                || capability.confirmationMode() == ConfirmationMode.ALWAYS;

        if (requiresConfirmation) {
            return new ValidationOutcome.AwaitingConfirmation(capability, detokenizedArgs, snapshot, proposal.summary());
        }

        return new ValidationOutcome.Ready(capability, detokenizedArgs, proposal.summary());
    }

    public boolean verifyPrecondition(CallerContext caller, String capabilityId, Map<String, Object> args, String expectedHash) {
        DomainValidator validator = domainValidators.get(capabilityId);
        if (validator == null) {
            return true;
        }
        return validator.verifyPrecondition(caller, args, expectedHash);
    }
}
