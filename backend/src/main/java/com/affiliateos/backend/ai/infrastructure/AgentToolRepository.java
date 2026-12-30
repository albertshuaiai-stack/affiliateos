package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.AgentTool;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentToolRepository extends JpaRepository<AgentTool, UUID> {

    Optional<AgentTool> findByCode(String code);

    List<AgentTool> findByCodeIn(Collection<String> codes);

    List<AgentTool> findByCodeInAndStatus(Collection<String> codes, AgentTool.Status status);

    Page<AgentTool> findByStatus(AgentTool.Status status, Pageable pageable);
}
