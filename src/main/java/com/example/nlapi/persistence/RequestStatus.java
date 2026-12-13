package com.example.nlapi.persistence;

public enum RequestStatus {
    RECEIVED,
    INTERPRETING,
    VALIDATING,
    AWAITING_INPUT,
    AWAITING_CONFIRMATION,
    READY,
    EXECUTING,
    RECONCILING,
    SUCCEEDED,
    FAILED,
    REJECTED,
    CANCELLED,
    EXPIRED;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED || this == REJECTED || this == CANCELLED || this == EXPIRED;
    }
}
