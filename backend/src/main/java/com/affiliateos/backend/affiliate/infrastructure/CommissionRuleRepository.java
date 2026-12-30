package com.affiliateos.backend.affiliate.infrastructure;

import com.affiliateos.backend.affiliate.domain.CommissionRule;
import com.affiliateos.backend.affiliate.domain.CommissionRuleStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommissionRuleRepository extends JpaRepository<CommissionRule, UUID> {

    Optional<CommissionRule> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM CommissionRule r WHERE r.id = :id AND r.workspaceId = :workspaceId")
    Optional<CommissionRule> findByIdAndWorkspaceIdForUpdate(
            @Param("id") UUID id,
            @Param("workspaceId") UUID workspaceId
    );

    List<CommissionRule> findAllByWorkspaceIdAndOfferIdOrderByEffectiveFromDesc(
            UUID workspaceId,
            UUID offerId
    );

    List<CommissionRule> findAllByWorkspaceIdAndOfferIdAndStatusOrderByEffectiveFromAsc(
            UUID workspaceId,
            UUID offerId,
            CommissionRuleStatus status
    );

    boolean existsByWorkspaceIdAndOfferIdAndExternalRuleId(
            UUID workspaceId,
            UUID offerId,
            String externalRuleId
    );

    Page<CommissionRule> findAllByWorkspaceIdAndOfferId(
            UUID workspaceId,
            UUID offerId,
            Pageable pageable
    );

    Page<CommissionRule> findAllByWorkspaceIdAndOfferIdAndStatus(
            UUID workspaceId,
            UUID offerId,
            CommissionRuleStatus status,
            Pageable pageable
    );
}
