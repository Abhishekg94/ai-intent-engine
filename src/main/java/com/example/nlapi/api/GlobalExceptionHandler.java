package com.example.nlapi.api;

import com.example.nlapi.observability.CorrelationIdFilter;
import com.example.nlapi.policy.FieldViolation;
import com.example.nlapi.policy.NlApiException;
import com.example.nlapi.policy.NlErrorCode;
import com.example.nlapi.privacy.SecretDetectedException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(NlApiException.class)
    public ResponseEntity<ProblemDetail> handleNlApiException(NlApiException ex, HttpServletRequest request) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(ex.getHttpStatus(), ex.getMessage());
        pd.setType(URI.create("https://api.example.com/errors/" + ex.getErrorCode().code().toLowerCase()));
        pd.setTitle(ex.getErrorCode().title());
        pd.setInstance(URI.create(request.getRequestURI()));
        pd.setProperty("errorCode", ex.getErrorCode().code());
        pd.setProperty("requestId", ex.getRequestId());
        pd.setProperty("correlationId", correlationId(request));
        pd.setProperty("retryable", ex.isRetryable());
        if (!ex.getViolations().isEmpty()) {
            pd.setProperty("violations", ex.getViolations());
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (ex.getRetryAfterSeconds() != null) {
            headers.set("Retry-After", String.valueOf(ex.getRetryAfterSeconds()));
        }
        return new ResponseEntity<>(pd, headers, ex.getHttpStatus());
    }

    @ExceptionHandler(SecretDetectedException.class)
    public ResponseEntity<ProblemDetail> handleSecretDetected(SecretDetectedException ex, HttpServletRequest request) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage());
        pd.setType(URI.create("https://api.example.com/errors/nl-005"));
        pd.setTitle(NlErrorCode.NL_005.title());
        pd.setInstance(URI.create(request.getRequestURI()));
        pd.setProperty("errorCode", NlErrorCode.NL_005.code());
        pd.setProperty("correlationId", correlationId(request));
        pd.setProperty("retryable", false);
        pd.setProperty("violations", List.of(new FieldViolation("intent", ex.getSecretType(), ex.getMessage())));
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(pd);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        List<FieldViolation> violations = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> new FieldViolation(fe.getField(), "INVALID_FIELD", fe.getDefaultMessage()))
                .toList();
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Request envelope validation failed.");
        pd.setType(URI.create("https://api.example.com/errors/bad-request"));
        pd.setTitle("Bad Request");
        pd.setInstance(URI.create(request.getRequestURI()));
        pd.setProperty("errorCode", "BAD_REQUEST");
        pd.setProperty("correlationId", correlationId(request));
        pd.setProperty("retryable", false);
        pd.setProperty("violations", violations);
        return ResponseEntity.badRequest()
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(pd);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadable(HttpMessageNotReadableException ex, HttpServletRequest request) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Malformed JSON request payload.");
        pd.setType(URI.create("https://api.example.com/errors/bad-request"));
        pd.setTitle("Malformed Request");
        pd.setInstance(URI.create(request.getRequestURI()));
        pd.setProperty("errorCode", "BAD_REQUEST");
        pd.setProperty("correlationId", correlationId(request));
        pd.setProperty("retryable", false);
        return ResponseEntity.badRequest()
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(pd);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleNotFoundOrBadArg(IllegalArgumentException ex, HttpServletRequest request) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        pd.setType(URI.create("https://api.example.com/errors/not-found"));
        pd.setTitle("Resource Not Found");
        pd.setInstance(URI.create(request.getRequestURI()));
        pd.setProperty("errorCode", "NOT_FOUND");
        pd.setProperty("correlationId", correlationId(request));
        pd.setProperty("retryable", false);
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(pd);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, HttpServletRequest request) {
        String corr = correlationId(request);
        log.error("Unhandled exception [correlationId={}]", corr, ex);
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "An internal platform error occurred.");
        pd.setType(URI.create("https://api.example.com/errors/internal-error"));
        pd.setTitle("Internal Server Error");
        pd.setInstance(URI.create(request.getRequestURI()));
        pd.setProperty("errorCode", "INTERNAL_ERROR");
        pd.setProperty("correlationId", corr);
        pd.setProperty("retryable", false);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(pd);
    }

    private static String correlationId(HttpServletRequest request) {
        Object attr = request.getAttribute(CorrelationIdFilter.REQUEST_ATTR);
        return attr != null ? attr.toString() : "unknown";
    }
}
