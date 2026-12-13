package com.example.nlapi.api;

import com.example.nlapi.api.dto.CapabilitySummaryResponse;
import com.example.nlapi.api.dto.UpdateCapabilityStatusRequest;
import com.example.nlapi.application.NlApiFacade;
import com.example.nlapi.security.CallerContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/capabilities")
@Tag(name = "Capability Administration", description = "Kill switch and lifecycle controls (ADMIN only)")
public class AdminCapabilityController {

    private final NlApiFacade facade;

    public AdminCapabilityController(NlApiFacade facade) {
        this.facade = facade;
    }

    @PatchMapping("/{capabilityId}/versions/{version}")
    @Operation(summary = "Toggle capability runtime status (ACTIVE / DISABLED / DEPRECATED)")
    public ResponseEntity<CapabilitySummaryResponse> updateStatus(
            @AuthenticationPrincipal CallerContext adminCaller,
            @PathVariable String capabilityId,
            @PathVariable String version,
            @Valid @RequestBody UpdateCapabilityStatusRequest request) {
        return ResponseEntity.ok(facade.updateCapabilityStatus(adminCaller, capabilityId, version, request.runtimeStatus()));
    }
}
