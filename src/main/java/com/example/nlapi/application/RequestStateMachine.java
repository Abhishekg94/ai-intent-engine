package com.example.nlapi.application;

import com.example.nlapi.persistence.RequestStatus;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class RequestStateMachine {

    private static final Map<RequestStatus, Set<RequestStatus>> ALLOWED = new EnumMap<>(RequestStatus.class);

    static {
        ALLOWED.put(RequestStatus.RECEIVED, EnumSet.of(RequestStatus.INTERPRETING, RequestStatus.REJECTED));
        ALLOWED.put(RequestStatus.INTERPRETING, EnumSet.of(RequestStatus.VALIDATING, RequestStatus.FAILED, RequestStatus.REJECTED));
        ALLOWED.put(RequestStatus.VALIDATING, EnumSet.of(
                RequestStatus.AWAITING_INPUT, RequestStatus.AWAITING_CONFIRMATION, RequestStatus.READY, RequestStatus.REJECTED));
        ALLOWED.put(RequestStatus.AWAITING_INPUT, EnumSet.of(
                RequestStatus.INTERPRETING, RequestStatus.CANCELLED, RequestStatus.EXPIRED, RequestStatus.REJECTED));
        ALLOWED.put(RequestStatus.AWAITING_CONFIRMATION, EnumSet.of(
                RequestStatus.READY, RequestStatus.CANCELLED, RequestStatus.EXPIRED, RequestStatus.REJECTED));
        ALLOWED.put(RequestStatus.READY, EnumSet.of(RequestStatus.EXECUTING, RequestStatus.REJECTED));
        ALLOWED.put(RequestStatus.EXECUTING, EnumSet.of(RequestStatus.SUCCEEDED, RequestStatus.FAILED, RequestStatus.RECONCILING));
        ALLOWED.put(RequestStatus.RECONCILING, EnumSet.of(RequestStatus.SUCCEEDED, RequestStatus.FAILED));
        ALLOWED.put(RequestStatus.SUCCEEDED, EnumSet.noneOf(RequestStatus.class));
        ALLOWED.put(RequestStatus.FAILED, EnumSet.noneOf(RequestStatus.class));
        ALLOWED.put(RequestStatus.REJECTED, EnumSet.noneOf(RequestStatus.class));
        ALLOWED.put(RequestStatus.CANCELLED, EnumSet.noneOf(RequestStatus.class));
        ALLOWED.put(RequestStatus.EXPIRED, EnumSet.noneOf(RequestStatus.class));
    }

    public RequestStatus transition(RequestStatus from, RequestStatus to) {
        if (!ALLOWED.getOrDefault(from, Set.of()).contains(to)) {
            throw new IllegalStateException("Illegal request state transition: " + from + " -> " + to);
        }
        return to;
    }
}
