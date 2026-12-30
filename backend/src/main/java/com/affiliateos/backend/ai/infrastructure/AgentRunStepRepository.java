package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.AgentRunStep;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentRunStepRepository extends JpaRepository<AgentRunStep, UUID> {

    List<AgentRunStep> findByRunIdOrderByStepIndexAsc(UUID runId);

    Page<AgentRunStep> findByRunIdAndWorkspaceId(UUID runId, UUID workspaceId, Pageable pageable);

    Optional<AgentRunStep> findByRunIdAndCallId(UUID runId, String callId);

    Optional<AgentRunStep> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
}
