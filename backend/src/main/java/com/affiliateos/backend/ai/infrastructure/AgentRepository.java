package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.Agent;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface AgentRepository extends JpaRepository<Agent, UUID>, JpaSpecificationExecutor<Agent> {

    Optional<Agent> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<Agent> findByWorkspaceIdAndCode(UUID workspaceId, String code);

    boolean existsByWorkspaceIdAndCode(UUID workspaceId, String code);

    Page<Agent> findByWorkspaceId(UUID workspaceId, Pageable pageable);

    Page<Agent> findByWorkspaceIdAndStatus(UUID workspaceId, Agent.Status status, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Agent a where a.id = :id and a.workspaceId = :workspaceId")
    Optional<Agent> findByIdAndWorkspaceIdForUpdate(@Param("id") UUID id, @Param("workspaceId") UUID workspaceId);
}
