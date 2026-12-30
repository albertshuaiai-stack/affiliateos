package com.affiliateos.backend.automation.web;

import com.affiliateos.backend.automation.application.TaskRunQueryService;
import com.affiliateos.backend.automation.application.TaskRunView;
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
@RequestMapping("/api/v1/workspaces/{workspaceId}/task-runs")
public class TaskRunController {

    private final TaskRunQueryService queryService;

    public TaskRunController(TaskRunQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    public ResponseEntity<TaskRunPageResponse> listTaskRuns(
            @PathVariable UUID workspaceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String taskType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String trigger,
            @RequestParam(required = false) String createdFrom,
            @RequestParam(required = false) String createdTo,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        Page<TaskRunView> runs = queryService.list(
                workspaceId, actorUserId, page, size, taskType, status, trigger, createdFrom, createdTo);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(TaskRunPageResponse.from(runs));
    }

    @GetMapping("/{taskRunId}")
    public ResponseEntity<TaskRunDetailResponse> getTaskRun(
            @PathVariable UUID workspaceId,
            @PathVariable UUID taskRunId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        TaskRunView view = queryService.get(workspaceId, actorUserId, taskRunId);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(TaskRunDetailResponse.from(view));
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
