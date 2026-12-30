package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.domain.TaskRun;
import com.affiliateos.backend.automation.domain.TaskRunStatus;
import com.affiliateos.backend.automation.domain.TaskTrigger;
import com.affiliateos.backend.automation.infrastructure.TaskRunRepository;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class TaskRunQueryService {

    private final TaskRunRepository taskRunRepository;
    private final WorkspaceAuthorizationService authorizationService;

    public TaskRunQueryService(
            TaskRunRepository taskRunRepository,
            WorkspaceAuthorizationService authorizationService
    ) {
        this.taskRunRepository = taskRunRepository;
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public Page<TaskRunView> list(
            UUID workspaceId,
            UUID actorUserId,
            int page,
            int size,
            String taskType,
            String status,
            String trigger,
            String createdFrom,
            String createdTo
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, AutomationPermissions.READ);
        validatePagination(page, size);
        TaskRunStatus statusFilter = parseStatus(status);
        TaskTrigger triggerFilter = parseTrigger(trigger);
        Instant from = parseDate(createdFrom, "createdFrom", false);
        Instant to = parseDate(createdTo, "createdTo", true);
        if (from != null && to != null && !from.isBefore(to)) {
            throw new AutomationValidationException("createdFrom must not be after createdTo.");
        }
        String taskTypeFilter = taskType == null || taskType.isBlank() ? null : taskType.trim();

        Specification<TaskRun> specification = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("workspaceId"), workspaceId));
            if (taskTypeFilter != null) {
                predicates.add(cb.equal(root.get("taskType"), taskTypeFilter));
            }
            if (statusFilter != null) {
                predicates.add(cb.equal(root.get("status"), statusFilter));
            }
            if (triggerFilter != null) {
                predicates.add(cb.equal(root.get("trigger"), triggerFilter));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), to));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Pageable pageable = PageRequest.of(
                page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
        return taskRunRepository.findAll(specification, pageable).map(TaskRunView::from);
    }

    @Transactional(readOnly = true)
    public TaskRunView get(UUID workspaceId, UUID actorUserId, UUID taskRunId) {
        authorizationService.requirePermission(actorUserId, workspaceId, AutomationPermissions.READ);
        return TaskRunView.from(taskRunRepository.findByIdAndWorkspaceId(taskRunId, workspaceId)
                .orElseThrow(TaskRunNotFoundException::new));
    }

    static void validatePagination(int page, int size) {
        if (page < 0) {
            throw new AutomationValidationException("page must be greater than or equal to 0.");
        }
        if (size < 1 || size > 100) {
            throw new AutomationValidationException("size must be between 1 and 100.");
        }
    }

    private static TaskRunStatus parseStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return null;
        }
        try {
            return TaskRunStatus.valueOf(rawStatus.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AutomationValidationException("status filter is invalid.");
        }
    }

    private static TaskTrigger parseTrigger(String rawTrigger) {
        if (rawTrigger == null || rawTrigger.isBlank()) {
            return null;
        }
        try {
            return TaskTrigger.valueOf(rawTrigger.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AutomationValidationException("trigger filter is invalid.");
        }
    }

    private static Instant parseDate(String rawDate, String field, boolean endExclusive) {
        if (rawDate == null || rawDate.isBlank()) {
            return null;
        }
        try {
            LocalDate date = LocalDate.parse(rawDate.trim());
            return (endExclusive ? date.plusDays(1) : date).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeParseException exception) {
            throw new AutomationValidationException(field + " must be a valid ISO date (yyyy-MM-dd).");
        }
    }
}
