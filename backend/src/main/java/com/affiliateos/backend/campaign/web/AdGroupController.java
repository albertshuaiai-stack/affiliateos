package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.campaign.application.AdGroupView;
import com.affiliateos.backend.campaign.application.CampaignManagementService;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/ad-groups")
public class AdGroupController {

    private final CampaignManagementService managementService;

    public AdGroupController(CampaignManagementService managementService) {
        this.managementService = managementService;
    }

    @PutMapping("/{adGroupId}")
    public ResponseEntity<AdGroupResponse> updateAdGroup(
            @PathVariable UUID workspaceId,
            @PathVariable UUID adGroupId,
            @Valid @RequestBody UpdateAdGroupRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        AdGroupView view = managementService.updateAdGroup(
                workspaceId, resolveUserId(jwt), adGroupId, request.name(), request.status());
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(AdGroupResponse.from(view));
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
