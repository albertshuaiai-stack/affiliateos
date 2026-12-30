package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.domain.ScheduledJob;
import com.affiliateos.backend.automation.domain.ScheduledJobStatus;
import com.affiliateos.backend.automation.infrastructure.ScheduledJobRepository;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class ScheduledJobQueryService {

    private final ScheduledJobRepository scheduledJobRepository;
    private final WorkspaceAuthorizationService authorizationService;
    private final ScheduledJobCatalogService catalogService;

    public ScheduledJobQueryService(
            ScheduledJobRepository scheduledJobRepository,
            WorkspaceAuthorizationService authorizationService,
            ScheduledJobCatalogService catalogService
    ) {
        this.scheduledJobRepository = scheduledJobRepository;
        this.authorizationService = authorizationService;
        this.catalogService = catalogService;
    }

    /**
     * Read endpoint for Phase 1. Ensures the system catalog jobs exist for the
     * workspace (idempotent, under the workspace lock) before listing.
     */
    @Transactional
    public Page<ScheduledJobView> list(
            UUID workspaceId,
            UUID actorUserId,
            int page,
            int size,
            String taskType,
            String status
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, AutomationPermissions.READ);
        TaskRunQueryService.validatePagination(page, size);
        ScheduledJobStatus statusFilter = parseStatus(status);
        String taskTypeFilter = taskType == null || taskType.isBlank() ? null : taskType.trim();

        catalogService.ensureJobsForWorkspace(workspaceId);

        Specification<ScheduledJob> specification = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("workspaceId"), workspaceId));
            if (taskTypeFilter != null) {
                predicates.add(cb.equal(root.get("taskType"), taskTypeFilter));
            }
            if (statusFilter != null) {
                predicates.add(cb.equal(root.get("status"), statusFilter));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Pageable pageable = PageRequest.of(
                page, size, Sort.by(Sort.Order.asc("nextRunAt"), Sort.Order.asc("id")));
        return scheduledJobRepository.findAll(specification, pageable).map(ScheduledJobView::from);
    }

    private static ScheduledJobStatus parseStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return null;
        }
        try {
            return ScheduledJobStatus.valueOf(rawStatus.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AutomationValidationException("status filter is invalid.");
        }
    }
}
