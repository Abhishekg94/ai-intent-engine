package com.example.nlapi.execution;

import java.util.Map;

public interface CapabilityAdapter {

    String adapterKey();

    AdapterExecutionResult execute(ExecutionContext ctx, Map<String, Object> arguments);

    default ReconciliationResult reconcile(ExecutionContext ctx) {
        return ReconciliationResult.unsupported();
    }

    record AdapterExecutionResult(
            String downstreamReference,
            Object payload
    ) {}

    record ReconciliationResult(
            ReconciliationState state,
            String downstreamReference,
            Object payload
    ) {
        public enum ReconciliationState { SUCCEEDED, NOT_APPLIED, STILL_UNKNOWN, UNSUPPORTED }

        public static ReconciliationResult succeeded(String ref, Object payload) {
            return new ReconciliationResult(ReconciliationState.SUCCEEDED, ref, payload);
        }

        public static ReconciliationResult notApplied() {
            return new ReconciliationResult(ReconciliationState.NOT_APPLIED, null, null);
        }

        public static ReconciliationResult stillUnknown() {
            return new ReconciliationResult(ReconciliationState.STILL_UNKNOWN, null, null);
        }

        public static ReconciliationResult unsupported() {
            return new ReconciliationResult(ReconciliationState.UNSUPPORTED, null, null);
        }
    }
}
