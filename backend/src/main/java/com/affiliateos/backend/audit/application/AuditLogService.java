package com.affiliateos.backend.audit.application;

import com.affiliateos.backend.audit.domain.AuditLog;
import com.affiliateos.backend.audit.infrastructure.AuditLogRepository;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/**
 * Single write entry point for {@code audit_logs} (4.12.1).
 *
 * <ul>
 *   <li>{@code recordSuccess}: same transaction as the business change
 *       (MANDATORY) - an audit failure rolls the business change back, an
 *       audit rollback removes the audit row (existing behaviour).</li>
 *   <li>{@code recordFailure} / {@code recordDenied}: independent transaction
 *       (REQUIRES_NEW) for the whitelisted security/financial events so the
 *       record survives a rolled-back business transaction and never blocks
 *       the main flow.</li>
 * </ul>
 *
 * Metadata is validated by {@link AuditLog} (sensitive key names, string
 * lengths) and bounded to 8 KiB here.
 */
@Service
public class AuditLogService {

    private static final int MAX_METADATA_BYTES = 8 * 1024;

    private final AuditLogRepository auditLogRepository;
    private final JsonMapper jsonMapper;

    public AuditLogService(
            AuditLogRepository auditLogRepository,
            JsonMapper jsonMapper
    ) {
        this.auditLogRepository = auditLogRepository;
        this.jsonMapper = jsonMapper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AuditLog recordSuccess(
            UUID actorUserId,
            UUID workspaceId,
            String action,
            String resourceType,
            String resourceId,
            Map<String, Object> metadata
    ) {
        return recordSuccess(
                actorUserId,
                workspaceId,
                action,
                resourceType,
                resourceId,
                metadata,
                AuditContext.none()
        );
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AuditLog recordSuccess(
            UUID actorUserId,
            UUID workspaceId,
            String action,
            String resourceType,
            String resourceId,
            Map<String, Object> metadata,
            AuditContext context
    ) {
        AuditContext effective = context == null ? AuditContext.none() : context;
        AuditLog auditLog = AuditLog.successful(
                actorUserId,
                workspaceId,
                action,
                resourceType,
                resourceId,
                metadata,
                effective.actorType(),
                effective.agentRunId(),
                effective.correlationId(),
                effective.ipAddress(),
                effective.userAgent()
        );
        return save(auditLog, metadata);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AuditLog recordFailure(
            UUID actorUserId,
            UUID workspaceId,
            String action,
            String resourceType,
            String resourceId,
            Map<String, Object> metadata
    ) {
        return recordFailure(
                actorUserId,
                workspaceId,
                action,
                resourceType,
                resourceId,
                metadata,
                AuditContext.none()
        );
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AuditLog recordFailure(
            UUID actorUserId,
            UUID workspaceId,
            String action,
            String resourceType,
            String resourceId,
            Map<String, Object> metadata,
            AuditContext context
    ) {
        AuditContext effective = context == null ? AuditContext.none() : context;
        AuditLog auditLog = AuditLog.failure(
                actorUserId,
                workspaceId,
                action,
                resourceType,
                resourceId,
                metadata,
                effective.actorType(),
                effective.agentRunId(),
                effective.correlationId(),
                effective.ipAddress(),
                effective.userAgent()
        );
        return save(auditLog, metadata);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AuditLog recordDenied(
            UUID actorUserId,
            UUID workspaceId,
            String action,
            String resourceType,
            String resourceId,
            Map<String, Object> metadata
    ) {
        return recordDenied(
                actorUserId,
                workspaceId,
                action,
                resourceType,
                resourceId,
                metadata,
                AuditContext.none()
        );
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AuditLog recordDenied(
            UUID actorUserId,
            UUID workspaceId,
            String action,
            String resourceType,
            String resourceId,
            Map<String, Object> metadata,
            AuditContext context
    ) {
        AuditContext effective = context == null ? AuditContext.none() : context;
        AuditLog auditLog = AuditLog.denied(
                actorUserId,
                workspaceId,
                action,
                resourceType,
                resourceId,
                metadata,
                effective.actorType(),
                effective.agentRunId(),
                effective.correlationId(),
                effective.ipAddress(),
                effective.userAgent()
        );
        return save(auditLog, metadata);
    }

    private AuditLog save(
            AuditLog auditLog,
            Map<String, Object> metadata
    ) {
        byte[] serialized;
        try {
            serialized = jsonMapper.writeValueAsBytes(auditLog.getMetadata());
        } catch (JacksonException exception) {
            throw new IllegalArgumentException(
                    "audit metadata is not serializable"
            );
        }
        if (serialized.length > MAX_METADATA_BYTES) {
            throw new IllegalArgumentException(
                    "audit metadata must not exceed 8 KiB"
            );
        }
        return auditLogRepository.save(auditLog);
    }
}
