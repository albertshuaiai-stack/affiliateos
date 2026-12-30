package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.application.AiExceptions.AgentNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentValidationException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentVersionNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.PromptVersionNotFoundException;
import com.affiliateos.backend.ai.domain.Agent;
import com.affiliateos.backend.ai.domain.AgentTool;
import com.affiliateos.backend.ai.domain.AgentVersion;
import com.affiliateos.backend.ai.domain.AgentVersionTool;
import com.affiliateos.backend.ai.domain.PromptVersion;
import com.affiliateos.backend.ai.infrastructure.AgentRepository;
import com.affiliateos.backend.ai.infrastructure.AgentToolRepository;
import com.affiliateos.backend.ai.infrastructure.AgentVersionRepository;
import com.affiliateos.backend.ai.infrastructure.AgentVersionToolRepository;
import com.affiliateos.backend.ai.infrastructure.PromptVersionRepository;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 4.8 control plane reads: agents/versions/prompts/tools (permission ai:read). */
@Service
public class AgentQueryService {

    private final WorkspaceAuthorizationService authorizationService;
    private final AgentRepository agentRepository;
    private final AgentVersionRepository agentVersionRepository;
    private final PromptVersionRepository promptVersionRepository;
    private final AgentToolRepository agentToolRepository;
    private final AgentVersionToolRepository agentVersionToolRepository;

    public AgentQueryService(
            WorkspaceAuthorizationService authorizationService,
            AgentRepository agentRepository,
            AgentVersionRepository agentVersionRepository,
            PromptVersionRepository promptVersionRepository,
            AgentToolRepository agentToolRepository,
            AgentVersionToolRepository agentVersionToolRepository
    ) {
        this.authorizationService = authorizationService;
        this.agentRepository = agentRepository;
        this.agentVersionRepository = agentVersionRepository;
        this.promptVersionRepository = promptVersionRepository;
        this.agentToolRepository = agentToolRepository;
        this.agentVersionToolRepository = agentVersionToolRepository;
    }

    @Transactional(readOnly = true)
    public Page<AiViews.AgentSummary> listAgents(
            UUID workspaceId, UUID actorUserId, int page, int size, String status) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.READ);
        Agent.Status parsedStatus = status == null || status.isBlank() ? null : parseAgentStatus(status);
        Pageable pageable = pageable(page, size);
        Specification<Agent> specification = (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(builder.equal(root.get("workspaceId"), workspaceId));
            if (parsedStatus != null) {
                predicates.add(builder.equal(root.get("status"), parsedStatus));
            }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
        return agentRepository.findAll(specification, pageable)
                .map(agent -> AiViews.AgentSummary.from(agent, currentPublishedVersion(agent.getId())));
    }

    @Transactional(readOnly = true)
    public AiViews.AgentDetail getAgent(UUID workspaceId, UUID actorUserId, UUID agentId) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.READ);
        Agent agent = agentRepository.findByIdAndWorkspaceId(agentId, workspaceId)
                .orElseThrow(AgentNotFoundException::new);
        List<AiViews.VersionSummary> versions = agentVersionRepository
                .findByAgentIdOrderByVersionDesc(agentId).stream()
                .map(AiViews.VersionSummary::from)
                .toList();
        return new AiViews.AgentDetail(
                AiViews.AgentSummary.from(agent, currentPublishedVersion(agentId)), versions);
    }

    @Transactional(readOnly = true)
    public AiViews.VersionDetail getVersion(
            UUID workspaceId, UUID actorUserId, UUID agentId, int versionNumber) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.READ);
        agentRepository.findByIdAndWorkspaceId(agentId, workspaceId).orElseThrow(AgentNotFoundException::new);
        AgentVersion version = agentVersionRepository.findByAgentIdAndVersion(agentId, versionNumber)
                .orElseThrow(AgentVersionNotFoundException::new);
        if (!version.getWorkspaceId().equals(workspaceId)) {
            throw new AgentVersionNotFoundException();
        }
        return versionDetail(version, toolCodes(version, workspaceId));
    }

    @Transactional(readOnly = true)
    public Page<AiViews.PromptView> listPrompts(
            UUID workspaceId, UUID actorUserId, int page, int size, String code, String status) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.READ);
        PromptVersion.Status parsedStatus = status == null || status.isBlank() ? null : parsePromptStatus(status);
        Pageable pageable = pageable(page, size);
        Specification<PromptVersion> specification = (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(builder.or(
                    builder.equal(root.get("workspaceId"), workspaceId),
                    builder.isNull(root.get("workspaceId"))));
            if (code != null && !code.isBlank()) {
                predicates.add(builder.equal(root.get("code"), code));
            }
            if (parsedStatus != null) {
                predicates.add(builder.equal(root.get("status"), parsedStatus));
            }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
        return promptVersionRepository.findAll(specification, pageable).map(AiViews.PromptView::from);
    }

    @Transactional(readOnly = true)
    public AiViews.PromptDetail getPrompt(UUID workspaceId, UUID actorUserId, UUID promptVersionId) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.READ);
        PromptVersion prompt = promptVersionRepository.findById(promptVersionId)
                .orElseThrow(PromptVersionNotFoundException::new);
        if (prompt.getWorkspaceId() != null && !prompt.getWorkspaceId().equals(workspaceId)) {
            throw new PromptVersionNotFoundException();
        }
        return new AiViews.PromptDetail(AiViews.PromptView.from(prompt), prompt.getContent(),
                prompt.getCreatedBy(), prompt.getPublishedBy());
    }

    @Transactional(readOnly = true)
    public Page<AiViews.ToolView> listTools(
            UUID workspaceId, UUID actorUserId, int page, int size, String status) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.READ);
        AgentTool.Status parsedStatus = status == null || status.isBlank() ? null : parseToolStatus(status);
        Pageable pageable = AgentQueryService.pageable(page, size);
        Page<AgentTool> tools = parsedStatus == null
                ? agentToolRepository.findAll(pageable)
                : agentToolRepository.findByStatus(parsedStatus, pageable);
        return tools.map(AiViews.ToolView::from);
    }

    // --------------------------------------------------------------- internals

    static Pageable pageable(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new AgentValidationException("page must be >= 0 and size must be between 1 and 100.");
        }
        return PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));
    }

    private Integer currentPublishedVersion(UUID agentId) {
        return agentVersionRepository
                .findFirstByAgentIdAndStatusOrderByVersionDesc(agentId, AgentVersion.Status.PUBLISHED)
                .map(AgentVersion::getVersion)
                .orElse(null);
    }

    private AiViews.VersionDetail versionDetail(AgentVersion version, List<String> toolCodes) {
        return new AiViews.VersionDetail(AiViews.VersionSummary.from(version), version.getModelParams(),
                version.getInputSchema(), version.getOutputSchema(), toolCodes, version.getPublishedBy());
    }

    private List<String> toolCodes(AgentVersion version, UUID workspaceId) {
        List<String> codes = new ArrayList<>();
        for (AgentVersionTool relation : agentVersionToolRepository
                .findByAgentVersionIdAndWorkspaceId(version.getId(), workspaceId)) {
            agentToolRepository.findById(relation.getToolId()).ifPresent(tool -> codes.add(tool.getCode()));
        }
        return codes;
    }

    private Agent.Status parseAgentStatus(String value) {
        try {
            return Agent.Status.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException("status is invalid.");
        }
    }

    private PromptVersion.Status parsePromptStatus(String value) {
        try {
            return PromptVersion.Status.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException("status is invalid.");
        }
    }

    private AgentTool.Status parseToolStatus(String value) {
        try {
            return AgentTool.Status.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException("status is invalid.");
        }
    }
}
