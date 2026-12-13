package com.example.nlapi.policy;

import com.example.nlapi.security.CallerContext;
import java.util.Map;

public interface ResourceAuthorizer {

    AuthzDecision authorize(CallerContext caller, String capabilityId, Map<String, Object> candidateArguments);

    record AuthzDecision(boolean allowed, String reasonCode) {
        public static AuthzDecision allow() {
            return new AuthzDecision(true, "ALLOWED");
        }

        public static AuthzDecision deny(String reasonCode) {
            return new AuthzDecision(false, reasonCode);
        }
    }
}
