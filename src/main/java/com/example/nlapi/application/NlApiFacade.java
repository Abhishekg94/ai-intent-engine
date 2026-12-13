package com.example.nlapi.application;

import com.example.nlapi.api.dto.CapabilitySummaryResponse;
import com.example.nlapi.api.dto.FollowUpRequest;
import com.example.nlapi.api.dto.NlRequestResponse;
import com.example.nlapi.api.dto.SubmitNlRequest;
import com.example.nlapi.security.CallerContext;
import java.util.List;

public interface NlApiFacade {

    ResponseWithHeaders submit(CallerContext caller, SubmitNlRequest request, String idempotencyKey, String correlationId);

    ResponseWithHeaders followUp(CallerContext caller, String requestId, FollowUpRequest followUp, String correlationId);

    NlRequestResponse getRequest(CallerContext caller, String requestId);

    List<CapabilitySummaryResponse> listCallerCapabilities(CallerContext caller);

    CapabilitySummaryResponse updateCapabilityStatus(CallerContext adminCaller, String capabilityId, String version, String runtimeStatus);

    record ResponseWithHeaders(NlRequestResponse body, boolean idempotencyReplayed, int httpStatus) {
        public static ResponseWithHeaders ok(NlRequestResponse body) {
            return new ResponseWithHeaders(body, false, 200);
        }

        public static ResponseWithHeaders replayed(NlRequestResponse body) {
            return new ResponseWithHeaders(body, true, 200);
        }
    }
}
