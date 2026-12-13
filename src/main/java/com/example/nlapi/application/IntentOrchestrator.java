package com.example.nlapi.application;

import com.example.nlapi.api.dto.CapabilitySummaryResponse;
import com.example.nlapi.api.dto.FollowUpRequest;
import com.example.nlapi.api.dto.NlRequestResponse;
import com.example.nlapi.api.dto.SubmitNlRequest;
import com.example.nlapi.audit.AuditOutboxWriter;
import com.example.nlapi.catalog.CapabilityDescriptor;
import com.example.nlapi.catalog.CapabilityRegistry;
import com.example.nlapi.catalog.CapabilitySelector;
import com.example.nlapi.config.NlApiProperties;
import com.example.nlapi.execution.AdapterRegistry;
import com.example.nlapi.execution.CapabilityAdapter;
import com.example.nlapi.execution.DownstreamTimeoutException;
import com.example.nlapi.execution.ExecutionContext;
import com.example.nlapi.execution.IdempotencyService;
import com.example.nlapi.llm.LlmInterpretationService;
import com.example.nlapi.llm.LlmNonRetryableException;
import com.example.nlapi.llm.LlmPlanProposal;
import com.example.nlapi.llm.LlmStructuredOutputException;
import com.example.nlapi.llm.LlmTransientException;
import com.example.nlapi.llm.PromptCapabilitySummary;
import com.example.nlapi.llm.PromptRegistry;
import com.example.nlapi.observability.NlApiMetrics;
import com.example.nlapi.persistence.ConfirmationRecordEntity;
import com.example.nlapi.persistence.ExecutionOutcome;
import com.example.nlapi.persistence.ExecutionRecordEntity;
import com.example.nlapi.persistence.ExecutionRecordRepository;
import com.example.nlapi.persistence.InterpretationTurnEntity;
import com.example.nlapi.persistence.InterpretationTurnRepository;
import com.example.nlapi.persistence.NlRequestEntity;
import com.example.nlapi.persistence.NlRequestRepository;
import com.example.nlapi.persistence.RequestStatus;
import com.example.nlapi.persistence.RuntimeStatus;
import com.example.nlapi.policy.FieldViolation;
import com.example.nlapi.policy.NlApiException;
import com.example.nlapi.policy.NlErrorCode;
import com.example.nlapi.policy.PreconditionSnapshot;
import com.example.nlapi.policy.ResourceAuthorizer;
import com.example.nlapi.policy.ValidationOutcome;
import com.example.nlapi.policy.ValidationPolicyPipeline;
import com.example.nlapi.privacy.PiiSanitizer;
import com.example.nlapi.security.CallerContext;
import com.example.nlapi.security.ConfirmationTokenService;
import com.example.nlapi.security.CryptoHashUtils;
import com.example.nlapi.security.RateAndTokenBudgetLimiter;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Core Intent Orchestrator (TPRD-001 §3.2 & §4).
 * Uses explicit short TransactionTemplate units: NEVER holds a DB transaction across LLM or downstream HTTP calls.
 */
@Service
public class IntentOrchestrator implements NlApiFacade {

    private static final Logger log = LoggerFactory.getLogger(IntentOrchestrator.class);
    private static final Set<String> SENSITIVE_TARGET_FIELDS = Set.of("productId", "orderId", "quantity", "deliveryAddressId");

    private final NlApiProperties properties;
    private final CapabilityRegistry capabilityRegistry;
    private final CapabilitySelector capabilitySelector;
    private final PromptRegistry promptRegistry;
    private final PiiSanitizer piiSanitizer;
    private final LlmInterpretationService llmService;
    private final ValidationPolicyPipeline validationPipeline;
    private final ResourceAuthorizer resourceAuthorizer;
    private final AdapterRegistry adapterRegistry;
    private final IdempotencyService idempotencyService;
    private final ConfirmationTokenService confirmationTokenService;
    private final RateAndTokenBudgetLimiter rateLimiter;
    private final RequestStateMachine stateMachine;
    private final NlRequestRepository requestRepository;
    private final InterpretationTurnRepository turnRepository;
    private final ExecutionRecordRepository executionRepository;
    private final AuditOutboxWriter auditWriter;
    private final NlApiMetrics metrics;
    private final TransactionTemplate txTemplate;
    private final ObjectMapper objectMapper;

    public IntentOrchestrator(NlApiProperties properties,
                              CapabilityRegistry capabilityRegistry,
                              CapabilitySelector capabilitySelector,
                              PromptRegistry promptRegistry,
                              PiiSanitizer piiSanitizer,
                              LlmInterpretationService llmService,
                              ValidationPolicyPipeline validationPipeline,
                              ResourceAuthorizer resourceAuthorizer,
                              AdapterRegistry adapterRegistry,
                              IdempotencyService idempotencyService,
                              ConfirmationTokenService confirmationTokenService,
                              RateAndTokenBudgetLimiter rateLimiter,
                              RequestStateMachine stateMachine,
                              NlRequestRepository requestRepository,
                              InterpretationTurnRepository turnRepository,
                              ExecutionRecordRepository executionRepository,
                              AuditOutboxWriter auditWriter,
                              NlApiMetrics metrics,
                              TransactionTemplate txTemplate,
                              ObjectMapper objectMapper) {
        this.properties = properties;
        this.capabilityRegistry = capabilityRegistry;
        this.capabilitySelector = capabilitySelector;
        this.promptRegistry = promptRegistry;
        this.piiSanitizer = piiSanitizer;
        this.llmService = llmService;
        this.validationPipeline = validationPipeline;
        this.resourceAuthorizer = resourceAuthorizer;
        this.adapterRegistry = adapterRegistry;
        this.idempotencyService = idempotencyService;
        this.confirmationTokenService = confirmationTokenService;
        this.rateLimiter = rateLimiter;
        this.stateMachine = stateMachine;
        this.requestRepository = requestRepository;
        this.turnRepository = turnRepository;
        this.executionRepository = executionRepository;
        this.auditWriter = auditWriter;
        this.metrics = metrics;
        this.txTemplate = txTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public ResponseWithHeaders submit(CallerContext caller,
                                      SubmitNlRequest request,
                                      String idempotencyKey,
                                      String correlationId) {
        long startedAt = System.currentTimeMillis();
        rateLimiter.checkRequestAllowed(caller);

        String payloadHash = CryptoHashUtils.sha256(CryptoHashUtils.canonicalJson(Map.of(
                "intent", request.intent().trim(),
                "locale", request.effectiveLocale()
        )));

        IdempotencyService.CheckResult idem = idempotencyService.checkAndAcquire(caller.tenantId(), idempotencyKey, payloadHash);
        if (idem.isReplay()) {
            NlRequestResponse prior = loadStoredResponse(caller, idem.existingRequestId());
            metrics.recordRequest(caller.tenantId(), prior.intent() != null ? prior.intent().capability() : null, "REPLAYED", null, System.currentTimeMillis() - startedAt);
            return ResponseWithHeaders.replayed(prior);
        }

        String requestId = "nlr_" + UUID.randomUUID().toString().replace("-", "").substring(0, 24);
        try {
            // Class A Secret Check & Class B Reversible Pseudonymization BEFORE persistence or LLM call
            PiiSanitizer.SanitizationResult sanitized = piiSanitizer.sanitize(requestId, request.intent());
            String intentSha256 = CryptoHashUtils.sha256(request.intent().trim());

            // Tx1: Persist RECEIVED -> INTERPRETING + Idempotency record + Outbox Audit
            txTemplate.executeWithoutResult(tx -> {
                OffsetDateTime now = OffsetDateTime.now();
                NlRequestEntity entity = new NlRequestEntity();
                entity.setRequestId(requestId);
                entity.setTenantId(caller.tenantId());
                entity.setPrincipalId(caller.principalId());
                entity.setCorrelationId(correlationId);
                entity.setLocale(request.effectiveLocale());
                entity.setStatus(stateMachine.transition(RequestStatus.RECEIVED, RequestStatus.INTERPRETING));
                entity.setIntentSha256(intentSha256);
                entity.setTurnCount((short) 0);
                entity.setMaxTurns((short) properties.orchestrator().maxClarificationTurns());
                entity.setCreatedAt(now);
                entity.setUpdatedAt(now);
                requestRepository.save(entity);

                if (idem.keyHash() != null) {
                    idempotencyService.persistDurableRecord(caller.tenantId(), idem.keyHash(), payloadHash, requestId);
                }
                auditWriter.record(requestId, caller.tenantId(), caller.principalId(),
                        "REQUEST_RECEIVED", "INTERPRETING",
                        Map.of("locale", request.effectiveLocale(), "piiTokensCreated", sanitized.tokensCreated()));
            });

            // External I/O (NO DB transaction held): select caller-allowed capabilities & call LLM
            List<CapabilityDescriptor> allowedCaps = capabilitySelector.selectForCaller(
                    caller.tenantId(), caller.scopes(), sanitized.sanitizedText());
            String systemPrompt = promptRegistry.buildSystemPrompt(toPromptSummaries(allowedCaps));
            String userPayload = promptRegistry.buildInitialUserPayload(request.effectiveLocale(), sanitized.sanitizedText());

            LlmInterpretationService.InterpretedPlanResult llmResult = invokeLlmSafely(requestId, caller, correlationId, systemPrompt, userPayload);

            // Deterministic 5-stage validation, state persistence, and execution if READY
            NlRequestResponse response = processValidationAndNextStep(
                    requestId, caller, correlationId, llmResult, idempotencyKey, 1, false, startedAt);
            return ResponseWithHeaders.ok(response);
        } finally {
            idempotencyService.releaseLock(caller.tenantId(), idempotencyKey);
        }
    }

    @Override
    public ResponseWithHeaders followUp(CallerContext caller,
                                        String requestId,
                                        FollowUpRequest followUp,
                                        String correlationId) {
        long startedAt = System.currentTimeMillis();
        rateLimiter.checkRequestAllowed(caller);

        NlRequestEntity req = requestRepository
                .findByRequestIdAndTenantIdAndPrincipalId(requestId, caller.tenantId(), caller.principalId())
                .orElseThrow(() -> new IllegalArgumentException("Request not found: " + requestId));

        return switch (followUp.responseType()) {
            case CANCEL -> ResponseWithHeaders.ok(handleCancel(caller, req, followUp.reason(), correlationId, startedAt));
            case CLARIFICATION -> ResponseWithHeaders.ok(handleClarification(caller, req, followUp, correlationId, startedAt));
            case CONFIRM -> handleConfirm(caller, req, followUp, correlationId, startedAt);
        };
    }

    @Override
    public NlRequestResponse getRequest(CallerContext caller, String requestId) {
        return loadStoredResponse(caller, requestId);
    }

    @Override
    public List<CapabilitySummaryResponse> listCallerCapabilities(CallerContext caller) {
        return capabilitySelector.selectForCaller(caller.tenantId(), caller.scopes(), "").stream()
                .map(IntentOrchestrator::toCapabilitySummary)
                .toList();
    }

    @Override
    public CapabilitySummaryResponse updateCapabilityStatus(CallerContext adminCaller,
                                                            String capabilityId,
                                                            String version,
                                                            String runtimeStatus) {
        RuntimeStatus parsed = RuntimeStatus.valueOf(runtimeStatus);
        CapabilityDescriptor updated = capabilityRegistry.updateRuntimeStatus(
                capabilityId, version, parsed, adminCaller.principalId());
        txTemplate.executeWithoutResult(tx -> auditWriter.record(
                "admin-op-" + UUID.randomUUID().toString().substring(0, 8),
                adminCaller.tenantId(), adminCaller.principalId(),
                "KILL_SWITCH_TOGGLED", parsed.name(),
                Map.of("capabilityId", capabilityId, "version", version, "runtimeStatus", parsed.name())));
        return toCapabilitySummary(updated);
    }

    private NlRequestResponse handleCancel(CallerContext caller, NlRequestEntity req, String reason, String correlationId, long startedAt) {
        if (req.getStatus() != RequestStatus.AWAITING_INPUT && req.getStatus() != RequestStatus.AWAITING_CONFIRMATION) {
            throw new NlApiException(NlErrorCode.NL_007, "Request in status '" + req.getStatus() + "' cannot be cancelled.", req.getRequestId());
        }
        piiSanitizer.purge(req.getRequestId());
        NlRequestResponse response = txTemplate.execute(tx -> {
            NlRequestEntity fresh = requestRepository.findById(req.getRequestId()).orElseThrow();
            OffsetDateTime now = OffsetDateTime.now();
            fresh.setStatus(stateMachine.transition(fresh.getStatus(), RequestStatus.CANCELLED));
            fresh.setUpdatedAt(now);
            NlRequestResponse env = new NlRequestResponse(
                    fresh.getRequestId(), RequestStatus.CANCELLED.name(),
                    new NlRequestResponse.IntentSummary(fresh.getCapabilityId(), fresh.getCapabilityVersion(), "Request cancelled by caller"),
                    null, null, fresh.getTurnCount(), fresh.getMaxTurns(), correlationId, now
            );
            fresh.setResponseEnvelope(serialize(env));
            requestRepository.save(fresh);
            auditWriter.record(fresh.getRequestId(), caller.tenantId(), caller.principalId(),
                    "REQUEST_CANCELLED", "CANCELLED",
                    Map.of("reason", reason != null ? reason : "caller_cancelled"));
            return env;
        });
        metrics.recordConfirmation(req.getCapabilityId(), "cancelled");
        metrics.recordRequest(caller.tenantId(), req.getCapabilityId(), RequestStatus.CANCELLED.name(), null, System.currentTimeMillis() - startedAt);
        return response;
    }

    private NlRequestResponse handleClarification(CallerContext caller,
                                                  NlRequestEntity req,
                                                  FollowUpRequest followUp,
                                                  String correlationId,
                                                  long startedAt) {
        if (req.getStatus() != RequestStatus.AWAITING_INPUT) {
            throw new NlApiException(NlErrorCode.NL_007, "Request is not awaiting clarification (current status: " + req.getStatus() + ").", req.getRequestId());
        }
        if (req.getExpiresAt() != null && !req.getExpiresAt().isAfter(OffsetDateTime.now())) {
            markExpired(req.getRequestId(), caller);
            throw new NlApiException(NlErrorCode.NL_011, "Clarification window has expired. Please submit a new request.", req.getRequestId());
        }
        if (req.getTurnCount() >= req.getMaxTurns()) {
            throw new NlApiException(NlErrorCode.NL_013, "Maximum clarification turns exceeded.", req.getRequestId());
        }
        if (followUp.value() == null || followUp.value().isBlank()) {
            throw new NlApiException(NlErrorCode.NL_005, HttpStatus.BAD_REQUEST, "Clarification 'value' is required.", req.getRequestId(), false, null,
                    List.of(new FieldViolation("value", "REQUIRED", "Clarification answer must not be blank")));
        }

        PiiSanitizer.SanitizationResult sanitized = piiSanitizer.sanitize(req.getRequestId(), followUp.value());
        InterpretationTurnEntity priorTurn = turnRepository.findTopByRequestIdOrderByTurnNumberDesc(req.getRequestId()).orElse(null);
        Map<String, Object> priorArgs = priorTurn != null ? deserializeMap(priorTurn.getSanitizedArguments()) : Map.of();
        List<String> priorMissing = priorTurn != null ? deserializeList(priorTurn.getMissingFields()) : List.of();

        // Transition AWAITING_INPUT -> INTERPRETING
        txTemplate.executeWithoutResult(tx -> {
            NlRequestEntity fresh = requestRepository.findById(req.getRequestId()).orElseThrow();
            fresh.setStatus(stateMachine.transition(fresh.getStatus(), RequestStatus.INTERPRETING));
            fresh.setUpdatedAt(OffsetDateTime.now());
            requestRepository.save(fresh);
        });

        // External LLM call (NO DB tx held)
        List<CapabilityDescriptor> allowedCaps = capabilitySelector.selectForCaller(caller.tenantId(), caller.scopes(), sanitized.sanitizedText());
        String systemPrompt = promptRegistry.buildSystemPrompt(toPromptSummaries(allowedCaps));
        String userPayload = promptRegistry.buildClarificationUserPayload(
                req.getLocale(),
                priorTurn != null ? priorTurn.getCapabilityId() : req.getCapabilityId(),
                priorTurn != null ? priorTurn.getCapabilityVersion() : req.getCapabilityVersion(),
                priorArgs, priorMissing, sanitized.sanitizedText()
        );

        LlmInterpretationService.InterpretedPlanResult llmResult = invokeLlmSafely(req.getRequestId(), caller, correlationId, systemPrompt, userPayload);

        // Argument-Diff Guard: detect silent mutation of previously extracted sensitive target fields
        boolean unexpectedTargetMutation = detectUnexpectedSensitiveMutation(priorArgs, llmResult.proposal().arguments(), priorMissing);
        if (unexpectedTargetMutation) {
            log.warn("Argument-diff guard detected mutation of previously locked target field on requestId={}; escalating to confirmation.", req.getRequestId());
        }

        int nextTurn = req.getTurnCount() + 1;
        return processValidationAndNextStep(req.getRequestId(), caller, correlationId, llmResult, "clarified-" + req.getRequestId(), nextTurn, unexpectedTargetMutation, startedAt);
    }

    private ResponseWithHeaders handleConfirm(CallerContext caller,
                                              NlRequestEntity req,
                                              FollowUpRequest followUp,
                                              String correlationId,
                                              long startedAt) {
        // Consume token atomically inside short DB tx
        ConfirmationTokenService.ConsumeOutcome consume = txTemplate.execute(tx ->
                confirmationTokenService.consumeAtomically(req.getRequestId(), caller, followUp.confirmationToken()));

        if (consume.status() == ConfirmationTokenService.ConsumeOutcome.Status.ALREADY_CONSUMED) {
            // Idempotent retry safety on network drops during CONFIRM (TPRD-001 §8.1)
            NlRequestEntity latest = requestRepository.findById(req.getRequestId()).orElseThrow();
            if (latest.getStatus() == RequestStatus.SUCCEEDED
                    || latest.getStatus() == RequestStatus.EXECUTING
                    || latest.getStatus() == RequestStatus.RECONCILING) {
                return ResponseWithHeaders.replayed(loadStoredResponse(caller, req.getRequestId()));
            }
            throw new NlApiException(NlErrorCode.NL_007, "Confirmation token has already been used.", req.getRequestId());
        }
        if (consume.status() == ConfirmationTokenService.ConsumeOutcome.Status.EXPIRED) {
            if (req.getStatus() == RequestStatus.AWAITING_CONFIRMATION) {
                markExpired(req.getRequestId(), caller);
            }
            metrics.recordConfirmation(req.getCapabilityId(), "expired");
            throw new NlApiException(NlErrorCode.NL_011, "Confirmation token has expired. Please submit a new request.", req.getRequestId());
        }
        if (consume.status() != ConfirmationTokenService.ConsumeOutcome.Status.CONSUMED) {
            throw new NlApiException(NlErrorCode.NL_007, "Invalid or mismatched confirmation token.", req.getRequestId());
        }

        ConfirmationRecordEntity confRec = consume.record();
        if (req.getStatus() != RequestStatus.AWAITING_CONFIRMATION) {
            throw new NlApiException(NlErrorCode.NL_007, "Request is not awaiting confirmation.", req.getRequestId());
        }

        // Re-load last turn arguments & detokenize
        InterpretationTurnEntity lastTurn = turnRepository.findTopByRequestIdOrderByTurnNumberDesc(req.getRequestId())
                .orElseThrow(() -> new NlApiException(NlErrorCode.NL_007, "No interpretation plan found for confirmation.", req.getRequestId()));
        Map<String, Object> detokenizedArgs = piiSanitizer.detokenize(req.getRequestId(), deserializeMap(lastTurn.getSanitizedArguments()));

        // Verify cryptographic plan hash binding
        String recomputedPlanHash = confirmationTokenService.computePlanHash(
                caller, req.getRequestId(), req.getCapabilityId(), req.getCapabilityVersion(), detokenizedArgs);
        if (!recomputedPlanHash.equals(confRec.getPlanHash())) {
            markRejected(req.getRequestId(), caller, NlErrorCode.NL_007, "Plan integrity verification failed.");
            throw new NlApiException(NlErrorCode.NL_007, "Confirmation plan integrity mismatch.", req.getRequestId());
        }

        // Re-verify capability kill switch, caller scopes, Resource AuthZ, and Preconditions (TOCTOU guard)
        CapabilityDescriptor capability = capabilityRegistry
                .findByIdAndVersion(req.getCapabilityId(), req.getCapabilityVersion())
                .filter(c -> c.runtimeStatus() == RuntimeStatus.ACTIVE)
                .orElseThrow(() -> {
                    markRejected(req.getRequestId(), caller, NlErrorCode.NL_001, "Capability disabled before confirmation.");
                    return new NlApiException(NlErrorCode.NL_001, "Capability is currently disabled.", req.getRequestId());
                });

        if (!caller.scopes().containsAll(capability.requiredScopes())
                || !resourceAuthorizer.authorize(caller, capability.id(), detokenizedArgs).allowed()) {
            markRejected(req.getRequestId(), caller, NlErrorCode.NL_006, "Authorization revoked before confirmation.");
            throw new NlApiException(NlErrorCode.NL_006, "Caller is no longer authorized to execute this operation.", req.getRequestId());
        }

        if (!validationPipeline.verifyPrecondition(caller, capability.id(), detokenizedArgs, confRec.getPreconditionHash())) {
            metrics.recordConfirmation(capability.id(), "drifted");
            markRejected(req.getRequestId(), caller, NlErrorCode.NL_012, "Business precondition changed before confirmation.");
            throw new NlApiException(NlErrorCode.NL_012, "Underlying state (such as price or inventory) changed before confirmation. Please submit a new request.", req.getRequestId());
        }

        txTemplate.executeWithoutResult(tx -> {
            NlRequestEntity fresh = requestRepository.findById(req.getRequestId()).orElseThrow();
            fresh.setStatus(stateMachine.transition(fresh.getStatus(), RequestStatus.READY));
            fresh.setUpdatedAt(OffsetDateTime.now());
            requestRepository.save(fresh);
            auditWriter.record(req.getRequestId(), caller.tenantId(), caller.principalId(),
                    "CONFIRMATION_CONSUMED", "READY", Map.of("capabilityId", capability.id()));
        });
        metrics.recordConfirmation(capability.id(), "confirmed");

        NlRequestResponse executed = executeReadyCapability(req.getRequestId(), caller, correlationId, capability, detokenizedArgs, "Confirmed " + capability.id(), startedAt);
        return ResponseWithHeaders.ok(executed);
    }

    private LlmInterpretationService.InterpretedPlanResult invokeLlmSafely(String requestId,
                                                                           CallerContext caller,
                                                                           String correlationId,
                                                                           String systemPrompt,
                                                                           String userPayload) {
        try {
            LlmInterpretationService.InterpretedPlanResult result = llmService.interpret(correlationId, systemPrompt, userPayload);
            rateLimiter.recordTokenUsage(caller.tenantId(), result.promptTokens() + result.completionTokens());
            metrics.recordLlmCall(result.providerId(), result.modelId(), result.promptVersion(),
                    result.repaired() ? "REPAIRED_SUCCESS" : "SUCCESS",
                    result.promptTokens(), result.completionTokens(), result.latencyMs());
            return result;
        } catch (LlmStructuredOutputException e) {
            metrics.recordLlmCall(properties.llm().provider(), properties.llm().modelId(), promptRegistry.promptVersion(), "INVALID_OUTPUT", 0, 0, 0);
            markFailed(requestId, caller, NlErrorCode.NL_004, "LLM structured output invalid");
            throw new NlApiException(NlErrorCode.NL_004, "Failed to produce a schema-valid execution plan.", requestId);
        } catch (LlmTransientException | CallNotPermittedException | BulkheadFullException e) {
            metrics.recordLlmCall(properties.llm().provider(), properties.llm().modelId(), promptRegistry.promptVersion(), "UNAVAILABLE", 0, 0, 0);
            markFailed(requestId, caller, NlErrorCode.NL_009, "LLM provider unavailable");
            throw new NlApiException(NlErrorCode.NL_009, "LLM provider is temporarily unavailable. Please retry.", requestId);
        } catch (LlmNonRetryableException e) {
            metrics.recordLlmCall(properties.llm().provider(), properties.llm().modelId(), promptRegistry.promptVersion(), "ERROR", 0, 0, 0);
            markFailed(requestId, caller, NlErrorCode.NL_009, "LLM provider configuration/client error");
            throw new NlApiException(NlErrorCode.NL_009, "LLM provider could not process the request.", requestId);
        }
    }

    private NlRequestResponse processValidationAndNextStep(String requestId,
                                                           CallerContext caller,
                                                           String correlationId,
                                                           LlmInterpretationService.InterpretedPlanResult llmResult,
                                                           String idempotencyKey,
                                                           int turnNumber,
                                                           boolean forceConfirmationEscalation,
                                                           long startedAt) {
        LlmPlanProposal proposal = llmResult.proposal();

        // Persist interpretation turn + move to VALIDATING
        txTemplate.executeWithoutResult(tx -> {
            OffsetDateTime now = OffsetDateTime.now();
            NlRequestEntity fresh = requestRepository.findById(requestId).orElseThrow();
            fresh.setStatus(stateMachine.transition(fresh.getStatus(), RequestStatus.VALIDATING));
            fresh.setTurnCount((short) turnNumber);
            fresh.setCapabilityId(proposal.capabilityId());
            fresh.setCapabilityVersion(proposal.capabilityVersion());
            fresh.setUpdatedAt(now);
            requestRepository.save(fresh);

            InterpretationTurnEntity turn = new InterpretationTurnEntity();
            turn.setTurnId(UUID.randomUUID().toString());
            turn.setRequestId(requestId);
            turn.setTurnNumber((short) turnNumber);
            turn.setModelId(llmResult.modelId());
            turn.setProviderId(llmResult.providerId());
            turn.setPromptVersion(llmResult.promptVersion());
            turn.setPromptChecksum(llmResult.promptChecksum());
            turn.setCapabilityId(proposal.capabilityId());
            turn.setCapabilityVersion(proposal.capabilityVersion());
            // Store ONLY pseudonymized/sanitized arguments (zero raw PII persisted)
            turn.setSanitizedArguments(serialize(proposal.arguments()));
            turn.setMissingFields(serialize(proposal.missingFields()));
            turn.setAmbiguities(serialize(proposal.ambiguities()));
            turn.setConfidence(BigDecimal.valueOf(proposal.confidence()));
            turn.setPromptTokens(llmResult.promptTokens());
            turn.setCompletionTokens(llmResult.completionTokens());
            turn.setLlmLatencyMs((int) Math.min(Integer.MAX_VALUE, llmResult.latencyMs()));
            turn.setCreatedAt(now);
            turnRepository.save(turn);
        });

        ValidationOutcome outcome = validationPipeline.evaluate(
                requestId, caller, proposal, turnNumber, properties.orchestrator().maxClarificationTurns(), forceConfirmationEscalation);

        if (outcome instanceof ValidationOutcome.Rejected rej) {
            piiSanitizer.purge(requestId);
            markRejected(requestId, caller, rej.errorCode(), rej.detail());
            metrics.recordValidationFailure(proposal.capabilityId(), rej.errorCode().code());
            metrics.recordRequest(caller.tenantId(), proposal.capabilityId(), RequestStatus.REJECTED.name(), rej.errorCode().code(), System.currentTimeMillis() - startedAt);
            throw new NlApiException(rej.errorCode(), null, rej.detail(), requestId, rej.errorCode().retryable(), null, rej.violations());
        }

        if (outcome instanceof ValidationOutcome.AwaitingInput awaiting) {
            NlRequestResponse resp = txTemplate.execute(tx -> {
                OffsetDateTime now = OffsetDateTime.now();
                OffsetDateTime expiresAt = now.plus(properties.orchestrator().clarificationTtl());
                NlRequestEntity fresh = requestRepository.findById(requestId).orElseThrow();
                fresh.setStatus(stateMachine.transition(fresh.getStatus(), RequestStatus.AWAITING_INPUT));
                fresh.setExpiresAt(expiresAt);
                fresh.setUpdatedAt(now);
                String capId = awaiting.capability() != null ? awaiting.capability().id() : null;
                String capVer = awaiting.capability() != null ? awaiting.capability().version() : null;
                fresh.setCapabilityId(capId);
                fresh.setCapabilityVersion(capVer);

                NlRequestResponse env = new NlRequestResponse(
                        requestId, RequestStatus.AWAITING_INPUT.name(),
                        new NlRequestResponse.IntentSummary(capId, capVer, awaiting.summary()),
                        null,
                        new NlRequestResponse.NextAction("CLARIFICATION", awaiting.question(), awaiting.requiredFields(), awaiting.options(), null, null, expiresAt),
                        fresh.getTurnCount(), fresh.getMaxTurns(), correlationId, now
                );
                fresh.setResponseEnvelope(serialize(env));
                requestRepository.save(fresh);
                auditWriter.record(requestId, caller.tenantId(), caller.principalId(),
                        "CLARIFICATION_REQUESTED", "AWAITING_INPUT",
                        Map.of("capabilityId", String.valueOf(capId), "missingFields", awaiting.requiredFields()));
                return env;
            });
            metrics.recordRequest(caller.tenantId(), awaiting.capability() != null ? awaiting.capability().id() : null, RequestStatus.AWAITING_INPUT.name(), null, System.currentTimeMillis() - startedAt);
            return resp;
        }

        if (outcome instanceof ValidationOutcome.AwaitingConfirmation awaitingConf) {
            CapabilityDescriptor cap = awaitingConf.capability();
            enforceIdempotencyHeaderIfRequired(cap, idempotencyKey, requestId, caller);

            NlRequestResponse resp = txTemplate.execute(tx -> {
                OffsetDateTime now = OffsetDateTime.now();
                ConfirmationTokenService.IssuedConfirmation issued = confirmationTokenService.issue(
                        requestId, caller, cap.id(), cap.version(),
                        awaitingConf.normalizedArguments(), awaitingConf.preconditionSnapshot(),
                        cap.confirmationTtlSeconds()
                );
                NlRequestEntity fresh = requestRepository.findById(requestId).orElseThrow();
                fresh.setStatus(stateMachine.transition(fresh.getStatus(), RequestStatus.AWAITING_CONFIRMATION));
                fresh.setCapabilityId(cap.id());
                fresh.setCapabilityVersion(cap.version());
                fresh.setExpiresAt(issued.expiresAt());
                fresh.setUpdatedAt(now);

                Map<String, Object> confSummary = new LinkedHashMap<>();
                confSummary.put("action", cap.id());
                confSummary.put("parameters", awaitingConf.normalizedArguments());
                if (awaitingConf.preconditionSnapshot() != null) {
                    confSummary.put("preconditions", awaitingConf.preconditionSnapshot().metadata());
                }

                // Store envelope WITHOUT plaintext token in DB response_envelope for extra safety; return token only in live response
                NlRequestResponse liveEnv = new NlRequestResponse(
                        requestId, RequestStatus.AWAITING_CONFIRMATION.name(),
                        new NlRequestResponse.IntentSummary(cap.id(), cap.version(), awaitingConf.summary()),
                        null,
                        new NlRequestResponse.NextAction("CONFIRM", null, List.of(), List.of(), issued.rawToken(), confSummary, issued.expiresAt()),
                        fresh.getTurnCount(), fresh.getMaxTurns(), correlationId, now
                );
                NlRequestResponse storedEnv = new NlRequestResponse(
                        requestId, RequestStatus.AWAITING_CONFIRMATION.name(),
                        liveEnv.intent(), null,
                        new NlRequestResponse.NextAction("CONFIRM", null, List.of(), List.of(), "[REDACTED]", confSummary, issued.expiresAt()),
                        fresh.getTurnCount(), fresh.getMaxTurns(), correlationId, now
                );
                fresh.setResponseEnvelope(serialize(storedEnv));
                requestRepository.save(fresh);
                auditWriter.record(requestId, caller.tenantId(), caller.principalId(),
                        "CONFIRMATION_ISSUED", "AWAITING_CONFIRMATION",
                        Map.of("capabilityId", cap.id(), "expiresAt", issued.expiresAt().toString()));
                return liveEnv;
            });
            metrics.recordConfirmation(cap.id(), "issued");
            metrics.recordRequest(caller.tenantId(), cap.id(), RequestStatus.AWAITING_CONFIRMATION.name(), null, System.currentTimeMillis() - startedAt);
            return resp;
        }

        // ValidationOutcome.Ready
        ValidationOutcome.Ready ready = (ValidationOutcome.Ready) outcome;
        enforceIdempotencyHeaderIfRequired(ready.capability(), idempotencyKey, requestId, caller);

        txTemplate.executeWithoutResult(tx -> {
            NlRequestEntity fresh = requestRepository.findById(requestId).orElseThrow();
            fresh.setStatus(stateMachine.transition(fresh.getStatus(), RequestStatus.READY));
            fresh.setCapabilityId(ready.capability().id());
            fresh.setCapabilityVersion(ready.capability().version());
            fresh.setUpdatedAt(OffsetDateTime.now());
            requestRepository.save(fresh);
        });

        return executeReadyCapability(requestId, caller, correlationId, ready.capability(), ready.normalizedArguments(), ready.summary(), startedAt);
    }

    private NlRequestResponse executeReadyCapability(String requestId,
                                                     CallerContext caller,
                                                     String correlationId,
                                                     CapabilityDescriptor capability,
                                                     Map<String, Object> normalizedArguments,
                                                     String summary,
                                                     long startedAt) {
        CapabilityAdapter adapter = adapterRegistry.find(capability.adapterKey())
                .orElseThrow(() -> {
                    markFailed(requestId, caller, NlErrorCode.NL_010, "No registered adapter for key " + capability.adapterKey());
                    return new NlApiException(NlErrorCode.NL_010, "Execution adapter is not registered.", requestId);
                });

        String downstreamKey = CryptoHashUtils.hmacSha256(
                properties.security().hmacSecret(),
                caller.tenantId() + ":" + requestId + ":" + capability.id()
        );

        // Tx: Mark EXECUTING + create ExecutionRecord (IN_PROGRESS)
        txTemplate.executeWithoutResult(tx -> {
            OffsetDateTime now = OffsetDateTime.now();
            NlRequestEntity fresh = requestRepository.findById(requestId).orElseThrow();
            fresh.setStatus(stateMachine.transition(fresh.getStatus(), RequestStatus.EXECUTING));
            fresh.setUpdatedAt(now);
            requestRepository.save(fresh);

            ExecutionRecordEntity exec = new ExecutionRecordEntity();
            exec.setExecutionId(UUID.randomUUID().toString());
            exec.setRequestId(requestId);
            exec.setTenantId(caller.tenantId());
            exec.setAdapterKey(capability.adapterKey());
            exec.setDownstreamIdempotencyKey(downstreamKey);
            exec.setOutcome(ExecutionOutcome.IN_PROGRESS);
            exec.setStartedAt(now);
            executionRepository.save(exec);
            auditWriter.record(requestId, caller.tenantId(), caller.principalId(),
                    "EXECUTION_STARTED", "EXECUTING", Map.of("adapterKey", capability.adapterKey()));
        });

        // External / Domain Execution (NO outer orchestrator DB tx held!)
        ExecutionContext execCtx = new ExecutionContext(requestId, caller.tenantId(), caller.principalId(), correlationId, downstreamKey);
        long execStart = System.currentTimeMillis();
        try {
            CapabilityAdapter.AdapterExecutionResult execResult = adapter.execute(execCtx, normalizedArguments);
            int latencyMs = (int) (System.currentTimeMillis() - execStart);
            piiSanitizer.purge(requestId);

            NlRequestResponse resp = txTemplate.execute(tx -> {
                OffsetDateTime now = OffsetDateTime.now();
                ExecutionRecordEntity exec = executionRepository.findByRequestId(requestId).orElseThrow();
                exec.setOutcome(ExecutionOutcome.SUCCEEDED);
                exec.setDownstreamReference(execResult.downstreamReference());
                exec.setDownstreamLatencyMs(latencyMs);
                exec.setCompletedAt(now);
                executionRepository.save(exec);

                NlRequestEntity fresh = requestRepository.findById(requestId).orElseThrow();
                fresh.setStatus(stateMachine.transition(fresh.getStatus(), RequestStatus.SUCCEEDED));
                fresh.setUpdatedAt(now);
                NlRequestResponse env = new NlRequestResponse(
                        requestId, RequestStatus.SUCCEEDED.name(),
                        new NlRequestResponse.IntentSummary(capability.id(), capability.version(), summary),
                        execResult.payload(), null, fresh.getTurnCount(), fresh.getMaxTurns(), correlationId, now
                );
                fresh.setResponseEnvelope(serialize(env));
                requestRepository.save(fresh);
                auditWriter.record(requestId, caller.tenantId(), caller.principalId(),
                        "EXECUTION_SUCCEEDED", "SUCCEEDED",
                        Map.of("capabilityId", capability.id(), "downstreamReference", String.valueOf(execResult.downstreamReference()), "latencyMs", latencyMs));
                return env;
            });
            metrics.recordRequest(caller.tenantId(), capability.id(), RequestStatus.SUCCEEDED.name(), null, System.currentTimeMillis() - startedAt);
            return resp;

        } catch (DownstreamTimeoutException e) {
            int latencyMs = (int) (System.currentTimeMillis() - execStart);
            txTemplate.executeWithoutResult(tx -> {
                OffsetDateTime now = OffsetDateTime.now();
                ExecutionRecordEntity exec = executionRepository.findByRequestId(requestId).orElseThrow();
                exec.setOutcome(ExecutionOutcome.UNKNOWN);
                exec.setDownstreamLatencyMs(latencyMs);
                exec.setNextReconcileAt(now.plusSeconds(5));
                exec.setErrorDetailCode("DOWNSTREAM_TIMEOUT");
                executionRepository.save(exec);

                NlRequestEntity fresh = requestRepository.findById(requestId).orElseThrow();
                fresh.setStatus(stateMachine.transition(fresh.getStatus(), RequestStatus.RECONCILING));
                fresh.setErrorCode(NlErrorCode.NL_010.code());
                fresh.setUpdatedAt(now);
                NlRequestResponse env = new NlRequestResponse(
                        requestId, RequestStatus.RECONCILING.name(),
                        new NlRequestResponse.IntentSummary(capability.id(), capability.version(), summary),
                        null, null, fresh.getTurnCount(), fresh.getMaxTurns(), correlationId, now
                );
                fresh.setResponseEnvelope(serialize(env));
                requestRepository.save(fresh);
                auditWriter.record(requestId, caller.tenantId(), caller.principalId(),
                        "EXECUTION_RECONCILING", "RECONCILING", Map.of("capabilityId", capability.id()));
            });
            metrics.recordRequest(caller.tenantId(), capability.id(), RequestStatus.RECONCILING.name(), NlErrorCode.NL_010.code(), System.currentTimeMillis() - startedAt);
            throw new NlApiException(NlErrorCode.NL_010, HttpStatus.GATEWAY_TIMEOUT,
                    "Downstream service timed out; outcome is being reconciled. Poll GET /api/v1/nl/requests/" + requestId + " before retrying.",
                    requestId, false, null, List.of());

        } catch (NlApiException e) {
            piiSanitizer.purge(requestId);
            markExecutionFailed(requestId, caller, e.getErrorCode(), e.getMessage());
            metrics.recordRequest(caller.tenantId(), capability.id(), RequestStatus.FAILED.name(), e.getErrorCode().code(), System.currentTimeMillis() - startedAt);
            throw e;
        } catch (Exception e) {
            piiSanitizer.purge(requestId);
            log.error("Downstream adapter error for requestId={} capability={}", requestId, capability.id(), e);
            markExecutionFailed(requestId, caller, NlErrorCode.NL_010, "Downstream service failure");
            metrics.recordRequest(caller.tenantId(), capability.id(), RequestStatus.FAILED.name(), NlErrorCode.NL_010.code(), System.currentTimeMillis() - startedAt);
            throw new NlApiException(NlErrorCode.NL_010, "Downstream domain service failed to complete the operation.", requestId);
        }
    }

    private void enforceIdempotencyHeaderIfRequired(CapabilityDescriptor capability, String idempotencyKey, String requestId, CallerContext caller) {
        if (capability.idempotencyRequired() && (idempotencyKey == null || idempotencyKey.isBlank())) {
            piiSanitizer.purge(requestId);
            markRejected(requestId, caller, NlErrorCode.NL_005, "Idempotency-Key header is required for mutating capability " + capability.id());
            throw new NlApiException(
                    NlErrorCode.NL_005, HttpStatus.BAD_REQUEST,
                    "Idempotency-Key header is required for state-changing capability '" + capability.id() + "'.",
                    requestId, false, null,
                    List.of(new FieldViolation("Idempotency-Key", "REQUIRED", "Header is required for mutating operations"))
            );
        }
    }

    private boolean detectUnexpectedSensitiveMutation(Map<String, Object> priorArgs,
                                                      Map<String, Object> newArgs,
                                                      List<String> priorMissing) {
        if (priorArgs == null || priorArgs.isEmpty() || newArgs == null) {
            return false;
        }
        for (String field : SENSITIVE_TARGET_FIELDS) {
            if (priorArgs.containsKey(field) && !priorMissing.contains(field)) {
                if (!Objects.equals(String.valueOf(priorArgs.get(field)), String.valueOf(newArgs.get(field)))) {
                    return true;
                }
            }
        }
        return false;
    }

    private NlRequestResponse loadStoredResponse(CallerContext caller, String requestId) {
        NlRequestEntity entity = requestRepository
                .findByRequestIdAndTenantIdAndPrincipalId(requestId, caller.tenantId(), caller.principalId())
                .orElseThrow(() -> new IllegalArgumentException("Request not found: " + requestId));
        if (entity.getResponseEnvelope() != null) {
            try {
                return objectMapper.readValue(entity.getResponseEnvelope(), NlRequestResponse.class);
            } catch (Exception ignored) {
            }
        }
        return new NlRequestResponse(
                entity.getRequestId(), entity.getStatus().name(),
                new NlRequestResponse.IntentSummary(entity.getCapabilityId(), entity.getCapabilityVersion(), ""),
                null, null, entity.getTurnCount(), entity.getMaxTurns(),
                entity.getCorrelationId(), entity.getUpdatedAt()
        );
    }

    private void markRejected(String requestId, CallerContext caller, NlErrorCode code, String reason) {
        txTemplate.executeWithoutResult(tx -> {
            NlRequestEntity fresh = requestRepository.findById(requestId).orElse(null);
            if (fresh != null && !fresh.getStatus().isTerminal()) {
                fresh.setStatus(stateMachine.transition(fresh.getStatus(), RequestStatus.REJECTED));
                fresh.setErrorCode(code.code());
                fresh.setUpdatedAt(OffsetDateTime.now());
                requestRepository.save(fresh);
                auditWriter.record(requestId, caller.tenantId(), caller.principalId(),
                        "REQUEST_REJECTED", code.code(), Map.of("reason", reason));
            }
        });
    }

    private void markFailed(String requestId, CallerContext caller, NlErrorCode code, String reason) {
        txTemplate.executeWithoutResult(tx -> {
            NlRequestEntity fresh = requestRepository.findById(requestId).orElse(null);
            if (fresh != null && !fresh.getStatus().isTerminal()) {
                fresh.setStatus(stateMachine.transition(fresh.getStatus(), RequestStatus.FAILED));
                fresh.setErrorCode(code.code());
                fresh.setUpdatedAt(OffsetDateTime.now());
                requestRepository.save(fresh);
                auditWriter.record(requestId, caller.tenantId(), caller.principalId(),
                        "REQUEST_FAILED", code.code(), Map.of("reason", reason));
            }
        });
    }

    private void markExecutionFailed(String requestId, CallerContext caller, NlErrorCode code, String reason) {
        txTemplate.executeWithoutResult(tx -> {
            OffsetDateTime now = OffsetDateTime.now();
            executionRepository.findByRequestId(requestId).ifPresent(exec -> {
                exec.setOutcome(ExecutionOutcome.FAILED);
                exec.setErrorDetailCode(code.code());
                exec.setCompletedAt(now);
                executionRepository.save(exec);
            });
            NlRequestEntity fresh = requestRepository.findById(requestId).orElse(null);
            if (fresh != null && !fresh.getStatus().isTerminal()) {
                fresh.setStatus(stateMachine.transition(fresh.getStatus(), RequestStatus.FAILED));
                fresh.setErrorCode(code.code());
                fresh.setUpdatedAt(now);
                requestRepository.save(fresh);
                auditWriter.record(requestId, caller.tenantId(), caller.principalId(),
                        "EXECUTION_FAILED", code.code(), Map.of("reason", reason));
            }
        });
    }

    private void markExpired(String requestId, CallerContext caller) {
        piiSanitizer.purge(requestId);
        txTemplate.executeWithoutResult(tx -> {
            NlRequestEntity fresh = requestRepository.findById(requestId).orElse(null);
            if (fresh != null && !fresh.getStatus().isTerminal()) {
                fresh.setStatus(stateMachine.transition(fresh.getStatus(), RequestStatus.EXPIRED));
                fresh.setErrorCode(NlErrorCode.NL_011.code());
                fresh.setUpdatedAt(OffsetDateTime.now());
                requestRepository.save(fresh);
                auditWriter.record(requestId, caller.tenantId(), caller.principalId(),
                        "REQUEST_EXPIRED", NlErrorCode.NL_011.code(), Map.of());
            }
        });
    }

    private static List<PromptCapabilitySummary> toPromptSummaries(List<CapabilityDescriptor> caps) {
        return caps.stream()
                .map(c -> new PromptCapabilitySummary(
                        c.id(), c.version(), c.description(), c.inputSchemaJson(),
                        c.examples().stream().map(e -> new PromptCapabilitySummary.Example(e.intent(), e.arguments())).toList()
                ))
                .toList();
    }

    private static CapabilitySummaryResponse toCapabilitySummary(CapabilityDescriptor c) {
        return new CapabilitySummaryResponse(
                c.id(), c.version(), c.domain(), c.riskLevel().name(), c.runtimeStatus().name(),
                c.idempotencyRequired(), c.confirmationMode().name(), c.description(), c.requiredScopes()
        );
    }

    private String serialize(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }

    private Map<String, Object> deserializeMap(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    private List<String> deserializeList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }
}
