package com.example.nlapi.policy;

import java.util.List;
import org.springframework.http.HttpStatus;

public class NlApiException extends RuntimeException {

    private final NlErrorCode errorCode;
    private final HttpStatus httpStatusOverride;
    private final String requestId;
    private final boolean retryable;
    private final Integer retryAfterSeconds;
    private final List<FieldViolation> violations;

    public NlApiException(NlErrorCode errorCode, String detail) {
        this(errorCode, null, detail, null, errorCode.retryable(), null, List.of());
    }

    public NlApiException(NlErrorCode errorCode, String detail, String requestId) {
        this(errorCode, null, detail, requestId, errorCode.retryable(), null, List.of());
    }

    public NlApiException(NlErrorCode errorCode,
                          HttpStatus httpStatusOverride,
                          String detail,
                          String requestId,
                          boolean retryable,
                          Integer retryAfterSeconds,
                          List<FieldViolation> violations) {
        super(detail);
        this.errorCode = errorCode;
        this.httpStatusOverride = httpStatusOverride;
        this.requestId = requestId;
        this.retryable = retryable;
        this.retryAfterSeconds = retryAfterSeconds;
        this.violations = violations != null ? List.copyOf(violations) : List.of();
    }

    public NlErrorCode getErrorCode() { return errorCode; }
    public HttpStatus getHttpStatus() { return httpStatusOverride != null ? httpStatusOverride : errorCode.httpStatus(); }
    public String getRequestId() { return requestId; }
    public boolean isRetryable() { return retryable; }
    public Integer getRetryAfterSeconds() { return retryAfterSeconds; }
    public List<FieldViolation> getViolations() { return violations; }
}
