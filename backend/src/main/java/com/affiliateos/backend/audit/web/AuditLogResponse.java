package com.affiliateos.backend.audit.web;

import com.affiliateos.backend.audit.domain.AuditLog;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record AuditLogResponse(
        UUID id,
        UUID workspaceId,
        UUID actorUserId,
        String actorType,
        UUID agentRunId,
        String correlationId,
        String action,
        String resourceType,
        String resourceId,
        String outcome,
        String ipAddress,
        String userAgent,
        Map<String, Object> metadata,
        Instant createdAt
) {

    public static AuditLogResponse from(AuditLog auditLog) {
        return new AuditLogResponse(
                auditLog.getId(),
                auditLog.getWorkspaceId(),
                auditLog.getActorUserId(),
                auditLog.getActorType(),
                auditLog.getAgentRunId(),
                auditLog.getCorrelationId(),
                auditLog.getAction(),
                auditLog.getResourceType(),
                auditLog.getResourceId(),
                auditLog.getOutcome(),
                auditLog.getIpAddress(),
                auditLog.getUserAgent(),
                auditLog.getMetadata(),
                auditLog.getCreatedAt()
        );
    }
}
