package com.affiliateos.backend.analytics.infrastructure;

import com.affiliateos.backend.analytics.domain.ReportingSettings;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ReportingSettingsRepository extends JpaRepository<ReportingSettings, UUID> {
}
