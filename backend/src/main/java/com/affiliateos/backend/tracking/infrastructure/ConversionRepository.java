package com.affiliateos.backend.tracking.infrastructure;

import com.affiliateos.backend.tracking.domain.Conversion;

import jakarta.persistence.LockModeType;

import com.affiliateos.backend.tracking.domain.ConversionStatus;
import com.affiliateos.backend.tracking.domain.MatchStatus;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Scoped-only repository (no unscoped findById/findAll/deleteById). The platform
 * idempotency lookup is always bounded by the network account (which itself
 * belongs to one workspace).
 */
public interface ConversionRepository extends Repository<Conversion, UUID> {

    Conversion save(Conversion conversion);

    Conversion saveAndFlush(Conversion conversion);

    Optional<Conversion> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Conversion c where c.id = :id and c.workspaceId = :workspaceId")
    Optional<Conversion> findByIdAndWorkspaceIdForUpdate(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Conversion c where c.workspaceId = :workspaceId "
            + "and c.networkAccountId = :networkAccountId and c.externalConversionId = :externalConversionId")
    Optional<Conversion> findForUpdateByAccountAndExternalId(
            UUID workspaceId, UUID networkAccountId, String externalConversionId);

    Optional<Conversion> findByWorkspaceIdAndNetworkAccountIdAndExternalConversionId(
            UUID workspaceId, UUID networkAccountId, String externalConversionId);

    Optional<Conversion> findByNetworkAccountIdAndExternalConversionId(
            UUID networkAccountId, String externalConversionId);

    boolean existsByNetworkAccountIdAndExternalConversionId(UUID networkAccountId, String externalConversionId);

    @Query("select c from Conversion c where c.workspaceId = :workspaceId "
            + "and c.campaignLocalDate between :from and :to "
            + "order by c.campaignLocalDate asc, c.id asc")
    List<Conversion> findPageByCampaignLocalDate(
            UUID workspaceId, LocalDate from, LocalDate to, Pageable pageable);

    @Query("select c from Conversion c where c.workspaceId = :workspaceId "
            + "and c.campaignLocalDate between :from and :to "
            + "and (c.campaignLocalDate > :afterDate or (c.campaignLocalDate = :afterDate and c.id > :afterId)) "
            + "order by c.campaignLocalDate asc, c.id asc")
    List<Conversion> findPageByCampaignLocalDateAfter(
            UUID workspaceId, LocalDate from, LocalDate to, LocalDate afterDate, UUID afterId, Pageable pageable);

    List<Conversion> findAllByWorkspaceIdOrderByReceivedAtAscIdAsc(UUID workspaceId, Pageable pageable);

    List<Conversion> findAllByWorkspaceIdAndReceivedAtBetweenOrderByReceivedAtAscIdAsc(
            UUID workspaceId, Instant fromInstant, Instant toInstant, Pageable pageable);

    List<Conversion> findAllByWorkspaceIdAndCampaignLocalDateBetweenAndTestFalseOrderByCampaignLocalDateAscIdAsc(
            UUID workspaceId, LocalDate from, LocalDate to);

    List<Conversion> findAllByWorkspaceIdOrderByConversionTimeDescIdDesc(UUID workspaceId);
}
