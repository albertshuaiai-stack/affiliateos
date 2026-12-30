package com.affiliateos.backend.automation.web;

import com.affiliateos.backend.automation.application.ScheduledJobQueryService;
import com.affiliateos.backend.automation.application.ScheduledJobView;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;

import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/scheduled-jobs")
public class ScheduledJobController {

    private final ScheduledJobQueryService queryService;

    public ScheduledJobController(ScheduledJobQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    public ResponseEntity<ScheduledJobPageResponse> listScheduledJobs(
            @PathVariable UUID workspaceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String taskType,
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        Page<ScheduledJobView> jobs = queryService.list(workspaceId, actorUserId, page, size, taskType, status);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(ScheduledJobPageResponse.from(jobs));
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
