package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.campaign.application.LaunchTaskManagementService;
import com.affiliateos.backend.campaign.application.LaunchTaskView;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/campaigns/{campaignId}/launch-tasks")
public class LaunchTaskController {

    private final LaunchTaskManagementService service;

    public LaunchTaskController(LaunchTaskManagementService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<LaunchTaskResponse> createLaunchTask(
            @PathVariable UUID workspaceId,
            @PathVariable UUID campaignId,
            @Valid @RequestBody CreateLaunchTaskRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        LaunchTaskView view = service.createLaunchTask(workspaceId, resolveUserId(jwt), campaignId,
                request.action(), request.trafficSourceAccountId(), request.adGroupId());
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(LaunchTaskResponse.from(view));
    }

    @GetMapping
    public ResponseEntity<List<LaunchTaskResponse>> listLaunchTasks(
            @PathVariable UUID workspaceId,
            @PathVariable UUID campaignId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        List<LaunchTaskResponse> tasks = service.listLaunchTasks(workspaceId, resolveUserId(jwt), campaignId)
                .stream().map(LaunchTaskResponse::from).toList();
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(tasks);
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
