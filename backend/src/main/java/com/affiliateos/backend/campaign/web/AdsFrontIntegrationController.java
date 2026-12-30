package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.campaign.application.AdsFrontIntegrationService;
import com.affiliateos.backend.campaign.application.LaunchResultCommand;
import com.affiliateos.backend.campaign.application.LaunchTaskView;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * ads_front machine API (R3-03): authenticated by the X-AO-Integration-Token
 * header (never in the URL); scoped to workspace + traffic source account.
 */
@RestController
@RequestMapping("/api/v1/integrations/ads-front")
public class AdsFrontIntegrationController {

    private static final String TOKEN_HEADER = "X-AO-Integration-Token";

    private final AdsFrontIntegrationService service;

    public AdsFrontIntegrationController(AdsFrontIntegrationService service) {
        this.service = service;
    }

    @GetMapping("/launch-tasks")
    public ResponseEntity<List<LaunchTaskResponse>> listLaunchTasks(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) UUID campaignId
    ) {
        List<LaunchTaskResponse> tasks = service.listTasks(token, status, campaignId)
                .stream().map(LaunchTaskResponse::from).toList();
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(tasks);
    }

    @PostMapping("/launch-tasks/{taskId}/claim")
    public ResponseEntity<LaunchTaskClaimResponse> claim(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @PathVariable UUID taskId
    ) {
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(LaunchTaskClaimResponse.from(service.claim(token, taskId)));
    }

    @PostMapping("/launch-tasks/{taskId}/results")
    public ResponseEntity<LaunchTaskResponse> submitResult(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @PathVariable UUID taskId,
            @RequestBody(required = false) SubmitLaunchResultRequest request
    ) {
        LaunchResultCommand command = request == null ? null : toCommand(request);
        LaunchTaskView view = service.submitResult(token, taskId, command);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(LaunchTaskResponse.from(view));
    }

    private static LaunchResultCommand toCommand(SubmitLaunchResultRequest request) {
        List<LaunchResultCommand.AdGroupBinding> groups = request.externalAdGroups() == null ? null
                : request.externalAdGroups().stream()
                        .map(binding -> binding == null ? null
                                : new LaunchResultCommand.AdGroupBinding(
                                        binding.adGroupId(), binding.externalAdGroupId()))
                        .toList();
        List<LaunchResultCommand.AdBinding> ads = request.externalAds() == null ? null
                : request.externalAds().stream()
                        .map(binding -> binding == null ? null
                                : new LaunchResultCommand.AdBinding(binding.adId(), binding.externalAdId()))
                        .toList();
        return new LaunchResultCommand(
                request.claimToken(), request.success(), request.externalAccountId(),
                request.externalCampaignId(), groups, ads, request.finalUrl(), request.trackingTemplate(),
                request.requestSummary(), request.responseSummary(), request.httpStatus(),
                request.errorCategory(), request.errorCode(), request.errorSummary(), request.rawHash(),
                request.startedAt(), request.finishedAt());
    }
}
