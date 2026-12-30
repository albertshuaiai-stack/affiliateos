package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.AgentVersionTool;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AgentVersionToolRepository extends JpaRepository<AgentVersionTool, AgentVersionTool.Key> {

    List<AgentVersionTool> findByAgentVersionId(UUID agentVersionId);

    List<AgentVersionTool> findByAgentVersionIdAndWorkspaceId(UUID agentVersionId, UUID workspaceId);

    boolean existsByAgentVersionIdAndToolId(UUID agentVersionId, UUID toolId);

    void deleteByAgentVersionId(UUID agentVersionId);
}
