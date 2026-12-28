package com.affiliateos.backend.audit.infrastructure;

import com.affiliateos.backend.audit.domain.AuditLog;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AuditLogRepository extends JpaRepository<AuditLog, UUID> {
}
