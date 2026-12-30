package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.campaign.application.AdGroupView;
import com.affiliateos.backend.campaign.application.CampaignManagementService;
import com.affiliateos.backend.campaign.application.CampaignQueryService;
import com.affiliateos.backend.campaign.application.CampaignView;

import jakarta.validation.Valid;

import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/campaigns")
public class CampaignController {

    private final CampaignQueryService queryService;
    private final CampaignManagementService managementService;

    public CampaignController(CampaignQueryService queryService, CampaignManagementService managementService) {
        this.queryService = queryService;
        this.managementService = managementService;
    }

    @PostMapping
    public ResponseEntity<CampaignResponse> createCampaign(
            @PathVariable UUID workspaceId,
            @Valid @RequestBody CreateCampaignRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        CampaignView view = managementService.createCampaign(
                workspaceId, resolveUserId(jwt), request.offerId(), request.name(), request.code(),
                request.description(), request.country(), request.language(), request.dailyBudget(),
                request.budgetCurrency(), request.targetType(), request.targetValue(), request.startDate(),
                request.endDate(), request.tags(), request.adGroupName(), request.trafficSourceCode());
        return noStore(HttpStatus.CREATED, CampaignResponse.from(view));
    }

    @GetMapping
    public ResponseEntity<CampaignPageResponse> listCampaigns(
            @PathVariable UUID workspaceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) UUID offerId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String country,
            @RequestParam(required = false) String tag,
            @RequestParam(required = false) String googleAdsCustomerId,
            @RequestParam(defaultValue = "false") boolean includeArchived,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Page<CampaignView> campaigns = queryService.listCampaigns(
                workspaceId, resolveUserId(jwt), page, size, offerId, status, country, tag,
                googleAdsCustomerId, includeArchived);
        return noStore(HttpStatus.OK, CampaignPageResponse.from(campaigns));
    }

    @GetMapping("/{campaignId}")
    public ResponseEntity<CampaignDetailResponse> getCampaign(
            @PathVariable UUID workspaceId,
            @PathVariable UUID campaignId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(HttpStatus.OK, CampaignDetailResponse.from(
                queryService.getCampaign(workspaceId, resolveUserId(jwt), campaignId)));
    }

    @PutMapping("/{campaignId}")
    public ResponseEntity<CampaignResponse> updateCampaign(
            @PathVariable UUID workspaceId,
            @PathVariable UUID campaignId,
            @Valid @RequestBody UpdateCampaignRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        CampaignView view = managementService.updateCampaign(
                workspaceId, resolveUserId(jwt), campaignId, request.name(), request.description(),
                request.dailyBudget(), request.budgetCurrency(), request.targetType(), request.targetValue(),
                request.startDate(), request.endDate(), request.tags());
        return noStore(HttpStatus.OK, CampaignResponse.from(view));
    }

    @PostMapping("/{campaignId}/pause")
    public ResponseEntity<CampaignResponse> pause(@PathVariable UUID workspaceId,
                                                  @PathVariable UUID campaignId,
                                                  @AuthenticationPrincipal Jwt jwt) {
        return noStore(HttpStatus.OK, CampaignResponse.from(
                managementService.changeStatus(workspaceId, resolveUserId(jwt), campaignId, "pause")));
    }

    @PostMapping("/{campaignId}/resume")
    public ResponseEntity<CampaignResponse> resume(@PathVariable UUID workspaceId,
                                                   @PathVariable UUID campaignId,
                                                   @AuthenticationPrincipal Jwt jwt) {
        return noStore(HttpStatus.OK, CampaignResponse.from(
                managementService.changeStatus(workspaceId, resolveUserId(jwt), campaignId, "resume")));
    }

    @PostMapping("/{campaignId}/complete")
    public ResponseEntity<CampaignResponse> complete(@PathVariable UUID workspaceId,
                                                     @PathVariable UUID campaignId,
                                                     @AuthenticationPrincipal Jwt jwt) {
        return noStore(HttpStatus.OK, CampaignResponse.from(
                managementService.changeStatus(workspaceId, resolveUserId(jwt), campaignId, "complete")));
    }

    @PostMapping("/{campaignId}/archive")
    public ResponseEntity<CampaignResponse> archive(@PathVariable UUID workspaceId,
                                                    @PathVariable UUID campaignId,
                                                    @AuthenticationPrincipal Jwt jwt) {
        return noStore(HttpStatus.OK, CampaignResponse.from(
                managementService.changeStatus(workspaceId, resolveUserId(jwt), campaignId, "archive")));
    }

    @PostMapping("/{campaignId}/ad-groups")
    public ResponseEntity<AdGroupResponse> createAdGroup(
            @PathVariable UUID workspaceId,
            @PathVariable UUID campaignId,
            @Valid @RequestBody CreateAdGroupRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        AdGroupView view = managementService.createAdGroup(
                workspaceId, resolveUserId(jwt), campaignId, request.name());
        return noStore(HttpStatus.CREATED, AdGroupResponse.from(view));
    }

    @GetMapping("/{campaignId}/ad-groups")
    public ResponseEntity<List<AdGroupResponse>> listAdGroups(
            @PathVariable UUID workspaceId,
            @PathVariable UUID campaignId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        List<AdGroupResponse> response = queryService
                .listAdGroups(workspaceId, resolveUserId(jwt), campaignId)
                .stream().map(AdGroupResponse::from).toList();
        return noStore(HttpStatus.OK, response);
    }

    private static <T> ResponseEntity<T> noStore(HttpStatus status, T body) {
        return ResponseEntity.status(status)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(body);
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
