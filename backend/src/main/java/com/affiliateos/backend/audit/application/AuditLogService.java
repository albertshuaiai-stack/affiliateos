package com.affiliateos.backend.audit.application;

import com.affiliateos.backend.audit.domain.AuditLog;
import com.affiliateos.backend.audit.infrastructure.AuditLogRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

@Service
public class AuditLogService {

    private final AuditLogRepository auditLogRepository;

    public AuditLogService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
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
        AuditLog auditLog = AuditLog.successful(
                actorUserId,
                workspaceId,
                action,
                resourceType,
                resourceId,
                metadata
        );

        return auditLogRepository.save(auditLog);
    }
}
