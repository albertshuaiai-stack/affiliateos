package com.affiliateos.backend.ai.web;

import com.affiliateos.backend.ai.application.AgentTaskService;
import com.affiliateos.backend.ai.application.AgentUsageService;
import com.affiliateos.backend.ai.application.AiViews;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 4.8 control plane: agent tasks, runs, steps and usage (design §4.1). */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}")
public class AiTaskController {

    private final AgentTaskService taskService;
    private final AgentUsageService usageService;

    public AiTaskController(AgentTaskService taskService, AgentUsageService usageService) {
        this.taskService = taskService;
        this.usageService = usageService;
    }

    // ------------------------------------------------------------------ tasks

    @PostMapping("/agent-tasks")
    public ResponseEntity<TaskResponse> createTask(
            @PathVariable UUID workspaceId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateTaskRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        AiViews.TaskCreated created = taskService.createTask(
                workspaceId, resolveUserId(jwt), idempotencyKey,
                new AgentTaskService.NewTask(
                        request.agentId(), request.agentVersionId(), request.title(), request.input(),
                        request.context(), request.timeoutSeconds(), request.maxTokens(), request.maxCost(),
                        request.priority(), request.triggerSource()));
        return noStore(created.created() ? HttpStatus.CREATED : HttpStatus.OK,
                TaskResponse.from(created.task()));
    }

    @GetMapping("/agent-tasks")
    public ResponseEntity<AiPageResponse<TaskResponse>> listTasks(
            @PathVariable UUID workspaceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) UUID agentId,
            @RequestParam(defaultValue = "false") boolean requestedByMe,
            @RequestParam(required = false) Instant createdFrom,
            @RequestParam(required = false) Instant createdTo,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Page<TaskResponse> tasks = taskService
                .listTasks(workspaceId, resolveUserId(jwt), page, size, status, agentId, requestedByMe,
                        createdFrom, createdTo)
                .map(TaskResponse::from);
        return noStore(HttpStatus.OK, AiPageResponse.from(tasks));
    }

    @GetMapping("/agent-tasks/{taskId}")
    public ResponseEntity<TaskDetailResponse> getTask(
            @PathVariable UUID workspaceId,
            @PathVariable UUID taskId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(HttpStatus.OK, TaskDetailResponse.from(
                taskService.getTask(workspaceId, resolveUserId(jwt), taskId)));
    }

    @PostMapping("/agent-tasks/{taskId}/pause")
    public ResponseEntity<TaskResponse> pauseTask(
            @PathVariable UUID workspaceId,
            @PathVariable UUID taskId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(HttpStatus.OK, TaskResponse.from(
                taskService.pauseTask(workspaceId, resolveUserId(jwt), taskId)));
    }

    @PostMapping("/agent-tasks/{taskId}/resume")
    public ResponseEntity<TaskResponse> resumeTask(
            @PathVariable UUID workspaceId,
            @PathVariable UUID taskId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(HttpStatus.OK, TaskResponse.from(
                taskService.resumeTask(workspaceId, resolveUserId(jwt), taskId)));
    }

    @PostMapping("/agent-tasks/{taskId}/cancel")
    public ResponseEntity<TaskResponse> cancelTask(
            @PathVariable UUID workspaceId,
            @PathVariable UUID taskId,
            @Valid @RequestBody(required = false) CancelTaskRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        String reason = request == null ? null : request.reason();
        return noStore(HttpStatus.OK, TaskResponse.from(
                taskService.cancelTask(workspaceId, resolveUserId(jwt), taskId, reason)));
    }

    @PostMapping("/agent-tasks/{taskId}/retry")
    public ResponseEntity<TaskResponse> retryTask(
            @PathVariable UUID workspaceId,
            @PathVariable UUID taskId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(HttpStatus.ACCEPTED, TaskResponse.from(
                taskService.retryTask(workspaceId, resolveUserId(jwt), taskId)));
    }

    @GetMapping("/agent-tasks/{taskId}/runs")
    public ResponseEntity<AiPageResponse<RunResponse>> listRuns(
            @PathVariable UUID workspaceId,
            @PathVariable UUID taskId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Page<RunResponse> runs = taskService
                .listRuns(workspaceId, resolveUserId(jwt), taskId, page, size)
                .map(RunResponse::from);
        return noStore(HttpStatus.OK, AiPageResponse.from(runs));
    }

    // ------------------------------------------------------------------- runs

    @GetMapping("/agent-runs/{runId}")
    public ResponseEntity<RunResponse> getRun(
            @PathVariable UUID workspaceId,
            @PathVariable UUID runId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(HttpStatus.OK, RunResponse.from(
                taskService.getRun(workspaceId, resolveUserId(jwt), runId)));
    }

    @GetMapping("/agent-runs/{runId}/steps")
    public ResponseEntity<AiPageResponse<StepResponse>> listSteps(
            @PathVariable UUID workspaceId,
            @PathVariable UUID runId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Page<StepResponse> steps = taskService
                .listSteps(workspaceId, resolveUserId(jwt), runId, page, size)
                .map(StepResponse::from);
        return noStore(HttpStatus.OK, AiPageResponse.from(steps));
    }

    // ------------------------------------------------------------------ usage

    @GetMapping("/agent-usage")
    public ResponseEntity<UsageResponse> getUsage(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) Instant dateFrom,
            @RequestParam(required = false) Instant dateTo,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(HttpStatus.OK, UsageResponse.from(
                usageService.getUsage(workspaceId, resolveUserId(jwt), dateFrom, dateTo)));
    }

    // -------------------------------------------------------------- internals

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

    // -------------------------------------------------------------------- DTOs

    public record CreateTaskRequest(
            UUID agentId,
            UUID agentVersionId,
            @Size(max = 200) String title,
            Map<String, Object> input,
            Map<String, Object> context,
            Integer timeoutSeconds,
            Long maxTokens,
            BigDecimal maxCost,
            Integer priority,
            String triggerSource
    ) {
    }

    public record CancelTaskRequest(@Size(max = 500) String reason) {
    }

    public record TaskResponse(
            UUID id,
            UUID agentId,
            UUID agentVersionId,
            String title,
            String status,
            int priority,
            UUID requestedBy,
            String triggerSource,
            Integer timeoutSeconds,
            Long maxTokens,
            BigDecimal maxCost,
            String failureCode,
            UUID finalRunId,
            Instant startedAt,
            Instant finishedAt,
            Instant createdAt,
            Instant updatedAt
    ) {
        static TaskResponse from(AiViews.TaskView view) {
            return new TaskResponse(view.id(), view.agentId(), view.agentVersionId(), view.title(), view.status(),
                    view.priority(), view.requestedBy(), view.triggerSource(), view.timeoutSeconds(),
                    view.maxTokens(), view.maxCost(), view.failureCode(), view.finalRunId(), view.startedAt(),
                    view.finishedAt(), view.createdAt(), view.updatedAt());
        }
    }

    public record RunResponse(
            UUID id,
            UUID taskId,
            int attempt,
            String status,
            UUID agentVersionId,
            UUID promptVersionId,
            String model,
            Map<String, Object> result,
            String errorCode,
            String errorMessage,
            int tokensInput,
            int tokensOutput,
            int tokensTotal,
            BigDecimal costAmount,
            String costCurrency,
            int toolCallCount,
            int approvalCount,
            int decisionCount,
            Instant startedAt,
            Instant finishedAt,
            Instant heartbeatAt,
            Instant createdAt,
            Instant updatedAt
    ) {
        static RunResponse from(AiViews.RunView view) {
            return new RunResponse(view.id(), view.taskId(), view.attempt(), view.status(), view.agentVersionId(),
                    view.promptVersionId(), view.model(), view.result(), view.errorCode(), view.errorMessage(),
                    view.tokensInput(), view.tokensOutput(), view.tokensTotal(), view.costAmount(),
                    view.costCurrency(), view.toolCallCount(), view.approvalCount(), view.decisionCount(),
                    view.startedAt(), view.finishedAt(), view.heartbeatAt(), view.createdAt(), view.updatedAt());
        }
    }

    public record StepResponse(
            UUID id,
            int stepIndex,
            String stepType,
            String status,
            UUID toolId,
            String toolCode,
            String callId,
            String name,
            String inputDigest,
            String outputDigest,
            Map<String, Object> detail,
            Instant startedAt,
            Instant finishedAt,
            Integer durationMs,
            String errorCode
    ) {
        static StepResponse from(AiViews.StepView view) {
            return new StepResponse(view.id(), view.stepIndex(), view.stepType(), view.status(), view.toolId(),
                    view.toolCode(), view.callId(), view.name(), view.inputDigest(), view.outputDigest(),
                    view.detail(), view.startedAt(), view.finishedAt(), view.durationMs(), view.errorCode());
        }
    }

    public record TaskDetailResponse(
            TaskResponse task,
            Map<String, Object> input,
            Map<String, Object> context,
            RunResponse latestRun,
            List<RunResponse> runs
    ) {
        static TaskDetailResponse from(AiViews.TaskDetail view) {
            return new TaskDetailResponse(
                    TaskResponse.from(view.task()), view.input(), view.context(),
                    view.latestRun() == null ? null : RunResponse.from(view.latestRun()),
                    view.runs().stream().map(RunResponse::from).toList());
        }
    }

    public record UsageResponse(Instant from, Instant to, List<UsageItemResponse> items) {
        static UsageResponse from(AiViews.UsageReport report) {
            return new UsageResponse(report.from(), report.to(),
                    report.items().stream().map(UsageItemResponse::from).toList());
        }
    }

    public record UsageItemResponse(
            String provider,
            String model,
            String currency,
            long promptTokens,
            long completionTokens,
            long totalTokens,
            long cachedInputTokens,
            long reasoningTokens,
            BigDecimal costAmount,
            long calls
    ) {
        static UsageItemResponse from(AiViews.UsageItem item) {
            return new UsageItemResponse(item.provider(), item.model(), item.currency(), item.promptTokens(),
                    item.completionTokens(), item.totalTokens(), item.cachedInputTokens(), item.reasoningTokens(),
                    item.costAmount(), item.calls());
        }
    }
}
