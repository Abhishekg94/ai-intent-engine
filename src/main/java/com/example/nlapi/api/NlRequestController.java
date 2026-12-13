package com.example.nlapi.api;

import com.example.nlapi.api.dto.CapabilitySummaryResponse;
import com.example.nlapi.api.dto.FollowUpRequest;
import com.example.nlapi.api.dto.NlRequestResponse;
import com.example.nlapi.api.dto.SubmitNlRequest;
import com.example.nlapi.application.NlApiFacade;
import com.example.nlapi.observability.CorrelationIdFilter;
import com.example.nlapi.policy.FieldViolation;
import com.example.nlapi.policy.NlApiException;
import com.example.nlapi.policy.NlErrorCode;
import com.example.nlapi.security.CallerContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/nl")
@Tag(name = "Natural Language POST API", description = "Intent-based natural language request submission, clarification, confirmation, and lookup")
public class NlRequestController {

    private static final Pattern IDEMPOTENCY_KEY_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{8,128}$");

    private final NlApiFacade facade;

    public NlRequestController(NlApiFacade facade) {
        this.facade = facade;
    }

    @PostMapping("/requests")
    @Operation(summary = "Submit a natural-language intent")
    public ResponseEntity<NlRequestResponse> submitRequest(
            @AuthenticationPrincipal CallerContext caller,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody SubmitNlRequest request,
            HttpServletRequest servletRequest) {
        if (idempotencyKey != null && !idempotencyKey.isBlank() && !IDEMPOTENCY_KEY_PATTERN.matcher(idempotencyKey).matches()) {
            throw new NlApiException(
                    NlErrorCode.NL_005, HttpStatus.BAD_REQUEST,
                    "Idempotency-Key header must be 8-128 characters matching [A-Za-z0-9._-].",
                    null, false, null,
                    List.of(new FieldViolation("Idempotency-Key", "INVALID_FORMAT", "Must be 8-128 ASCII chars"))
            );
        }
        String correlationId = String.valueOf(servletRequest.getAttribute(CorrelationIdFilter.REQUEST_ATTR));
        NlApiFacade.ResponseWithHeaders result = facade.submit(caller, request, idempotencyKey, correlationId);
        return buildResponse(result);
    }

    @PostMapping("/requests/{requestId}/responses")
    @Operation(summary = "Submit clarification answer, explicit CONFIRM, or explicit CANCEL")
    public ResponseEntity<NlRequestResponse> submitFollowUp(
            @AuthenticationPrincipal CallerContext caller,
            @PathVariable String requestId,
            @Valid @RequestBody FollowUpRequest followUp,
            HttpServletRequest servletRequest) {
        String correlationId = String.valueOf(servletRequest.getAttribute(CorrelationIdFilter.REQUEST_ATTR));
        NlApiFacade.ResponseWithHeaders result = facade.followUp(caller, requestId, followUp, correlationId);
        return buildResponse(result);
    }

    @GetMapping("/requests/{requestId}")
    @Operation(summary = "Retrieve caller-scoped natural-language request status and outcome")
    public ResponseEntity<NlRequestResponse> getRequest(
            @AuthenticationPrincipal CallerContext caller,
            @PathVariable String requestId) {
        return ResponseEntity.ok(facade.getRequest(caller, requestId));
    }

    @GetMapping("/capabilities")
    @Operation(summary = "List active capabilities visible to the authenticated caller")
    public ResponseEntity<List<CapabilitySummaryResponse>> listCapabilities(
            @AuthenticationPrincipal CallerContext caller) {
        return ResponseEntity.ok(facade.listCallerCapabilities(caller));
    }

    private static ResponseEntity<NlRequestResponse> buildResponse(NlApiFacade.ResponseWithHeaders result) {
        HttpHeaders headers = new HttpHeaders();
        if (result.idempotencyReplayed()) {
            headers.set("Idempotency-Replayed", "true");
        }
        return ResponseEntity.status(result.httpStatus()).headers(headers).body(result.body());
    }
}
