package com.affiliateos.backend.audit.application;

import com.affiliateos.backend.audit.domain.AuditLog;
import com.affiliateos.backend.audit.infrastructure.AuditLogRepository;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Read-only audit query API (4.12.1): {@code audit:read} (OWNER/ADMIN) plus
 * strict workspace scoping. Filters are applied with conditional predicates so
 * that a missing filter never produces an untyped SQL parameter. Span is
 * limited to 366 days; page size to 100.
 */
@Service
public class AuditLogQueryService {

    private static final String AUDIT_READ = "audit:read";
    private static final int MAX_PAGE_SIZE = 100;
    private static final Duration MAX_SPAN = Duration.ofDays(366);
    private static final Set<String> OUTCOMES =
            Set.of("SUCCESS", "FAILURE", "DENIED");

    private final AuditLogRepository auditLogRepository;
    private final WorkspaceAuthorizationService authorizationService;

    public AuditLogQueryService(
            AuditLogRepository auditLogRepository,
            WorkspaceAuthorizationService authorizationService
    ) {
        this.auditLogRepository = auditLogRepository;
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public Page<AuditLog> listAuditLogs(
            UUID userId,
            UUID workspaceId,
            AuditLogFilter filter,
            int page,
            int size
    ) {
        authorizationService.requirePermission(
                userId,
                workspaceId,
                AUDIT_READ
        );
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidAuditQueryException(
                    "Page must be non-negative and size must be between 1 and 100."
            );
        }
        AuditLogFilter effective = filter == null ? AuditLogFilter.empty() : filter;
        if (effective.outcome() != null
                && !OUTCOMES.contains(effective.outcome())) {
            throw new InvalidAuditQueryException(
                    "outcome must be one of SUCCESS, FAILURE, DENIED."
            );
        }
        if (effective.from() != null && effective.to() != null) {
            if (effective.from().isAfter(effective.to())) {
                throw new InvalidAuditQueryException(
                        "from must not be after to."
                );
            }
            if (Duration.between(effective.from(), effective.to())
                    .compareTo(MAX_SPAN) > 0) {
                throw new InvalidAuditQueryException(
                        "The query span must not exceed 366 days."
                );
            }
        }

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.desc("createdAt"),
                        Sort.Order.desc("id")
                )
        );
        return auditLogRepository.findAll(
                specification(workspaceId, effective),
                pageable
        );
    }

    @Transactional(readOnly = true)
    public AuditLog getAuditLog(
            UUID userId,
            UUID workspaceId,
            UUID auditLogId
    ) {
        authorizationService.requirePermission(
                userId,
                workspaceId,
                AUDIT_READ
        );
        return auditLogRepository
                .findByIdAndWorkspaceId(auditLogId, workspaceId)
                .orElseThrow(AuditLogNotFoundException::new);
    }

    private static Specification<AuditLog> specification(
            UUID workspaceId,
            AuditLogFilter filter
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("workspaceId"), workspaceId));
            if (filter.action() != null) {
                predicates.add(cb.equal(root.get("action"), filter.action()));
            }
            if (filter.actorUserId() != null) {
                predicates.add(cb.equal(root.get("actorUserId"), filter.actorUserId()));
            }
            if (filter.resourceType() != null) {
                predicates.add(cb.equal(root.get("resourceType"), filter.resourceType()));
            }
            if (filter.resourceId() != null) {
                predicates.add(cb.equal(root.get("resourceId"), filter.resourceId()));
            }
            if (filter.outcome() != null) {
                predicates.add(cb.equal(root.get("outcome"), filter.outcome()));
            }
            if (filter.from() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), filter.from()));
            }
            if (filter.to() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), filter.to()));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    public record AuditLogFilter(
            String action,
            UUID actorUserId,
            String resourceType,
            String resourceId,
            String outcome,
            Instant from,
            Instant to
    ) {

        public AuditLogFilter {
            action = normalize(action, 120, "action");
            resourceType = normalize(resourceType, 100, "resourceType");
            resourceId = normalize(resourceId, 128, "resourceId");
            outcome = outcome == null || outcome.isBlank()
                    ? null
                    : outcome.trim().toUpperCase(java.util.Locale.ROOT);
        }

        public static AuditLogFilter empty() {
            return new AuditLogFilter(null, null, null, null, null, null, null);
        }

        private static String normalize(String value, int maxLength, String field) {
            if (value == null || value.isBlank()) {
                return null;
            }
            String trimmed = value.trim();
            if (trimmed.length() > maxLength) {
                throw new InvalidAuditQueryException(
                        field + " must not exceed " + maxLength + " characters."
                );
            }
            return trimmed;
        }
    }
}
