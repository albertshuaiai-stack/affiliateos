package com.affiliateos.backend.tracking.infrastructure;

import com.affiliateos.backend.tracking.domain.MetricDayState;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MetricDayStateRepository extends Repository<MetricDayState, UUID> {

    MetricDayState save(MetricDayState state);

    MetricDayState saveAndFlush(MetricDayState state);

    Optional<MetricDayState> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<MetricDayState> findByWorkspaceIdAndTrafficSourceAccountIdAndReportDate(
            UUID workspaceId, UUID trafficSourceAccountId, LocalDate reportDate);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from MetricDayState s where s.workspaceId = :workspaceId "
            + "and s.trafficSourceAccountId = :trafficSourceAccountId and s.reportDate = :reportDate")
    Optional<MetricDayState> findForUpdateByAccountAndDate(
            UUID workspaceId, UUID trafficSourceAccountId, LocalDate reportDate);

    List<MetricDayState> findAllByWorkspaceIdAndReportDateBetweenOrderByReportDateAsc(
            UUID workspaceId, LocalDate from, LocalDate to);
}
