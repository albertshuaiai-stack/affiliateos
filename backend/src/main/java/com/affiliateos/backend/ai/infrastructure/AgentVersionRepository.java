package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.AgentVersion;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentVersionRepository extends JpaRepository<AgentVersion, UUID> {

    Optional<AgentVersion> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<AgentVersion> findByAgentIdAndVersion(UUID agentId, int version);

    Optional<AgentVersion> findFirstByAgentIdOrderByVersionDesc(UUID agentId);

    Optional<AgentVersion> findFirstByAgentIdAndStatusOrderByVersionDesc(UUID agentId, AgentVersion.Status status);

    List<AgentVersion> findByAgentIdOrderByVersionDesc(UUID agentId);

    Optional<AgentVersion> findByIdAndAgentId(UUID id, UUID agentId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from AgentVersion v where v.id = :id and v.workspaceId = :workspaceId")
    Optional<AgentVersion> findByIdAndWorkspaceIdForUpdate(@Param("id") UUID id, @Param("workspaceId") UUID workspaceId);
}
