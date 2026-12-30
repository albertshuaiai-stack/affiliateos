package com.affiliateos.backend.ai.application;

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
import com.affiliateos.backend.ai.application.AiExceptions.AgentDataConflictException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentValidationException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentVersionNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.InvalidAgentStateException;
import com.affiliateos.backend.ai.application.AiExceptions.PromptVersionNotFoundException;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 4.8 control plane - agent/prompt/version management (design §4 管理面 + §11 4.8.2).
 * Write flow: lock Workspace -> requirePermissionForUpdate -> target rows -> audit (MANDATORY tx).
 */
@Service
public class AgentManagementService {

    private static final String RESOURCE_AGENT = "AGENT";
    private static final String RESOURCE_AGENT_VERSION = "AGENT_VERSION";
    private static final String RESOURCE_PROMPT_VERSION = "PROMPT_VERSION";

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final AgentRepository agentRepository;
    private final AgentVersionRepository agentVersionRepository;
    private final PromptVersionRepository promptVersionRepository;
    private final AgentToolRepository agentToolRepository;
    private final AgentVersionToolRepository agentVersionToolRepository;

    public AgentManagementService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            AgentRepository agentRepository,
            AgentVersionRepository agentVersionRepository,
            PromptVersionRepository promptVersionRepository,
            AgentToolRepository agentToolRepository,
            AgentVersionToolRepository agentVersionToolRepository
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.agentRepository = agentRepository;
        this.agentVersionRepository = agentVersionRepository;
        this.promptVersionRepository = promptVersionRepository;
        this.agentToolRepository = agentToolRepository;
        this.agentVersionToolRepository = agentVersionToolRepository;
    }

    // ------------------------------------------------------------------ agents

    @Transactional
    public AiViews.AgentSummary createAgent(
            UUID workspaceId, UUID actorUserId, String code, String name, String description) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AiPermissions.MANAGE);
        if (code == null || !code.matches("^[a-z][a-z0-9_-]*$") || code.length() > 64) {
            throw new AgentValidationException("code must match ^[a-z][a-z0-9_-]*$ and be at most 64 characters.");
        }
        if (agentRepository.existsByWorkspaceIdAndCode(workspaceId, code)) {
            throw new AgentDataConflictException("An agent with this code already exists in the workspace.");
        }
        Instant now = Instant.now();
        Agent agent;
        try {
            agent = Agent.create(workspaceId, code, name, description, actorUserId, now);
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException(exception.getMessage());
        }
        agentRepository.saveAndFlush(agent);
        auditLogService.recordSuccess(actorUserId, workspaceId, "AGENT_CREATED", RESOURCE_AGENT,
                agent.getId().toString(), AiAudit.metadata("code", agent.getCode()));
        return AiViews.AgentSummary.from(agent, null);
    }

    @Transactional
    public AiViews.AgentSummary updateAgent(
            UUID workspaceId, UUID actorUserId, UUID agentId, String name, String description) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AiPermissions.MANAGE);
        Agent agent = agentRepository.findByIdAndWorkspaceIdForUpdate(agentId, workspaceId)
                .orElseThrow(AgentNotFoundException::new);
        try {
            agent.update(name, description, Instant.now());
        } catch (IllegalStateException exception) {
            throw new InvalidAgentStateException(exception.getMessage());
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException(exception.getMessage());
        }
        agentRepository.saveAndFlush(agent);
        auditLogService.recordSuccess(actorUserId, workspaceId, "AGENT_UPDATED", RESOURCE_AGENT,
                agent.getId().toString(), AiAudit.metadata("code", agent.getCode(), "status", agent.getStatus().name()));
        return summary(agent);
    }

    @Transactional
    public AiViews.AgentSummary archiveAgent(UUID workspaceId, UUID actorUserId, UUID agentId) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AiPermissions.MANAGE);
        Agent agent = agentRepository.findByIdAndWorkspaceIdForUpdate(agentId, workspaceId)
                .orElseThrow(AgentNotFoundException::new);
        try {
            agent.archive(Instant.now());
        } catch (IllegalStateException exception) {
            throw new InvalidAgentStateException(exception.getMessage());
        }
        agentRepository.saveAndFlush(agent);
        auditLogService.recordSuccess(actorUserId, workspaceId, "AGENT_ARCHIVED", RESOURCE_AGENT,
                agent.getId().toString(), AiAudit.metadata("code", agent.getCode(), "status", agent.getStatus().name()));
        return summary(agent);
    }

    // ----------------------------------------------------------------- prompts

    @Transactional
    public AiViews.PromptDetail createPrompt(
            UUID workspaceId,
            UUID actorUserId,
            String code,
            String name,
            String content,
            List<Map<String, Object>> variables
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AiPermissions.MANAGE);
        if (code == null || !code.matches("^[a-z][a-z0-9_-]*$") || code.length() > 80) {
            throw new AgentValidationException("code must match ^[a-z][a-z0-9_-]*$ and be at most 80 characters.");
        }
        int version = promptVersionRepository
                .findFirstByWorkspaceIdAndCodeOrderByVersionDesc(workspaceId, code)
                .map(existing -> existing.getVersion() + 1)
                .orElse(1);
        PromptVersion prompt;
        try {
            prompt = PromptVersion.createDraft(workspaceId, code, version, name, content, variables,
                    actorUserId, Instant.now());
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException(exception.getMessage());
        }
        promptVersionRepository.saveAndFlush(prompt);
        auditLogService.recordSuccess(actorUserId, workspaceId, "PROMPT_VERSION_CREATED", RESOURCE_PROMPT_VERSION,
                prompt.getId().toString(), AiAudit.metadata("code", prompt.getCode(), "version", prompt.getVersion(),
                        "contentHash", prompt.getContentHash()));
        return promptDetail(prompt);
    }

    @Transactional
    public AiViews.PromptDetail publishPrompt(UUID workspaceId, UUID actorUserId, UUID promptVersionId) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AiPermissions.MANAGE);
        PromptVersion prompt = promptVersionRepository.findByIdAndWorkspaceIdForUpdate(promptVersionId, workspaceId)
                .orElseThrow(PromptVersionNotFoundException::new);
        try {
            prompt.publish(actorUserId, Instant.now());
        } catch (IllegalStateException exception) {
            throw new InvalidAgentStateException(exception.getMessage());
        }
        promptVersionRepository.saveAndFlush(prompt);
        auditLogService.recordSuccess(actorUserId, workspaceId, "PROMPT_VERSION_PUBLISHED", RESOURCE_PROMPT_VERSION,
                prompt.getId().toString(), AiAudit.metadata("code", prompt.getCode(), "version", prompt.getVersion(),
                        "contentHash", prompt.getContentHash()));
        return promptDetail(prompt);
    }

    // ---------------------------------------------------------------- versions

    @Transactional
    public AiViews.VersionDetail createVersion(
            UUID workspaceId,
            UUID actorUserId,
            UUID agentId,
            UUID promptVersionId,
            String model,
            Map<String, Object> modelParams,
            Map<String, Object> inputSchema,
            Map<String, Object> outputSchema,
            Integer timeoutSeconds,
            Long maxTokens,
            BigDecimal maxCost,
            List<String> toolCodes
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AiPermissions.MANAGE);
        Agent agent = agentRepository.findByIdAndWorkspaceIdForUpdate(agentId, workspaceId)
                .orElseThrow(AgentNotFoundException::new);
        if (agent.getStatus() == Agent.Status.ARCHIVED) {
            throw new InvalidAgentStateException("An archived agent cannot receive new versions.");
        }
        if (promptVersionId == null) {
            throw new AgentValidationException("promptVersionId is required.");
        }
        PromptVersion prompt = promptVersionRepository.findById(promptVersionId).orElse(null);
        if (prompt == null) {
            throw new AgentValidationException("promptVersionId does not reference an existing prompt version.");
        }
        if (prompt.getWorkspaceId() != null && !prompt.getWorkspaceId().equals(workspaceId)) {
            throw new AgentValidationException("promptVersionId must belong to this workspace or be a system prompt.");
        }
        if (outputSchema == null || outputSchema.isEmpty()) {
            throw new AgentValidationException("outputSchema must be a non-empty JSON Schema object.");
        }
        List<AgentTool> tools = resolveTools(toolCodes);
        int version = agentVersionRepository.findFirstByAgentIdOrderByVersionDesc(agentId)
                .map(existing -> existing.getVersion() + 1)
                .orElse(1);
        Instant now = Instant.now();
        AgentVersion entity;
        try {
            entity = AgentVersion.createDraft(
                    workspaceId, agentId, version, promptVersionId, model, modelParams, inputSchema, outputSchema,
                    timeoutSeconds == null ? 600 : timeoutSeconds, maxTokens, maxCost, actorUserId, now);
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException(exception.getMessage());
        }
        agentVersionRepository.saveAndFlush(entity);
        for (AgentTool tool : tools) {
            agentVersionToolRepository.save(AgentVersionTool.create(
                    entity.getId(), tool.getId(), workspaceId, Map.of(), now));
        }
        agentVersionToolRepository.flush();
        auditLogService.recordSuccess(actorUserId, workspaceId, "AGENT_VERSION_CREATED", RESOURCE_AGENT_VERSION,
                entity.getId().toString(), AiAudit.metadata("agentId", agentId.toString(), "version", version,
                        "model", entity.getModel(), "promptVersionId", promptVersionId.toString()));
        return versionDetail(entity, tools.stream().map(AgentTool::getCode).toList());
    }

    @Transactional
    public AiViews.VersionDetail publishVersion(
            UUID workspaceId, UUID actorUserId, UUID agentId, int versionNumber) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AiPermissions.MANAGE);
        Agent agent = agentRepository.findByIdAndWorkspaceIdForUpdate(agentId, workspaceId)
                .orElseThrow(AgentNotFoundException::new);
        if (agent.getStatus() == Agent.Status.ARCHIVED) {
            throw new InvalidAgentStateException("Versions of an archived agent cannot be published.");
        }
        AgentVersion version = agentVersionRepository.findByAgentIdAndVersion(agentId, versionNumber)
                .orElseThrow(AgentVersionNotFoundException::new);
        if (!version.getWorkspaceId().equals(workspaceId)) {
            throw new AgentVersionNotFoundException();
        }
        if (version.getStatus() != AgentVersion.Status.DRAFT) {
            throw new InvalidAgentStateException("Only a DRAFT agent version can be published.");
        }
        List<AgentTool> tools = selfCheck(version, workspaceId);
        try {
            version.publish(actorUserId, Instant.now());
        } catch (IllegalStateException exception) {
            throw new InvalidAgentStateException(exception.getMessage());
        }
        agentVersionRepository.saveAndFlush(version);
        auditLogService.recordSuccess(actorUserId, workspaceId, "AGENT_VERSION_PUBLISHED", RESOURCE_AGENT_VERSION,
                version.getId().toString(), AiAudit.metadata("agentId", agentId.toString(), "version", versionNumber,
                        "model", version.getModel(), "promptVersionId", version.getPromptVersionId().toString()));
        return versionDetail(version, tools.stream().map(AgentTool::getCode).toList());
    }

    @Transactional
    public AiViews.VersionDetail archiveVersion(
            UUID workspaceId, UUID actorUserId, UUID agentId, int versionNumber) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AiPermissions.MANAGE);
        agentRepository.findByIdAndWorkspaceIdForUpdate(agentId, workspaceId)
                .orElseThrow(AgentNotFoundException::new);
        AgentVersion version = agentVersionRepository.findByAgentIdAndVersion(agentId, versionNumber)
                .orElseThrow(AgentVersionNotFoundException::new);
        if (!version.getWorkspaceId().equals(workspaceId)) {
            throw new AgentVersionNotFoundException();
        }
        try {
            version.archive(Instant.now());
        } catch (IllegalStateException exception) {
            throw new InvalidAgentStateException(exception.getMessage());
        }
        agentVersionRepository.saveAndFlush(version);
        auditLogService.recordSuccess(actorUserId, workspaceId, "AGENT_VERSION_ARCHIVED", RESOURCE_AGENT_VERSION,
                version.getId().toString(), AiAudit.metadata("agentId", agentId.toString(), "version", versionNumber));
        return versionDetail(version, toolCodes(version, workspaceId));
    }

    // --------------------------------------------------------------- internals

    private List<AgentTool> resolveTools(List<String> toolCodes) {
        if (toolCodes == null || toolCodes.isEmpty()) {
            return List.of();
        }
        Set<String> uniqueCodes = new LinkedHashSet<>();
        for (String code : toolCodes) {
            if (code == null || code.isBlank()) {
                throw new AgentValidationException("toolCodes must not contain blank values.");
            }
            uniqueCodes.add(code);
        }
        List<AgentTool> tools = new ArrayList<>();
        for (String code : uniqueCodes) {
            AgentTool tool = agentToolRepository.findByCode(code)
                    .orElseThrow(() -> new AgentValidationException("Unknown tool code: " + code));
            tools.add(tool);
        }
        return tools;
    }

    /** Publish self-check (design 4.8 §6.1): prompt published + same workspace/global, whitelist non-empty, tools active, HIGH write tools require approval. */
    private List<AgentTool> selfCheck(AgentVersion version, UUID workspaceId) {
        PromptVersion prompt = promptVersionRepository.findById(version.getPromptVersionId()).orElse(null);
        if (prompt == null || prompt.getStatus() != PromptVersion.Status.PUBLISHED) {
            throw new InvalidAgentStateException("The referenced prompt version must exist and be PUBLISHED.");
        }
        if (prompt.getWorkspaceId() != null && !prompt.getWorkspaceId().equals(workspaceId)) {
            throw new InvalidAgentStateException("The referenced prompt version must belong to this workspace or be a system prompt.");
        }
        if (version.getModel() == null || version.getModel().isBlank()) {
            throw new InvalidAgentStateException("The agent version must have a model.");
        }
        Map<String, Object> outputSchema = version.getOutputSchema();
        if (outputSchema == null || outputSchema.isEmpty()) {
            throw new InvalidAgentStateException("The agent version must have an output schema.");
        }
        List<AgentVersionTool> whitelist = agentVersionToolRepository
                .findByAgentVersionIdAndWorkspaceId(version.getId(), workspaceId);
        if (whitelist.isEmpty()) {
            throw new InvalidAgentStateException("The tool whitelist must not be empty.");
        }
        List<AgentTool> tools = new ArrayList<>();
        for (AgentVersionTool relation : whitelist) {
            AgentTool tool = agentToolRepository.findById(relation.getToolId())
                    .orElseThrow(() -> new InvalidAgentStateException("A whitelisted tool no longer exists."));
            if (tool.getStatus() != AgentTool.Status.ACTIVE) {
                throw new InvalidAgentStateException("Whitelisted tool is not active: " + tool.getCode());
            }
            if (tool.getSideEffect() == AgentTool.SideEffect.WRITE
                    && tool.getRiskLevel() == AgentTool.RiskLevel.HIGH
                    && !tool.isRequiresApproval()) {
                throw new InvalidAgentStateException("HIGH risk write tool must require approval: " + tool.getCode());
            }
            tools.add(tool);
        }
        return tools;
    }

    private List<String> toolCodes(AgentVersion version, UUID workspaceId) {
        List<String> codes = new ArrayList<>();
        for (AgentVersionTool relation : agentVersionToolRepository
                .findByAgentVersionIdAndWorkspaceId(version.getId(), workspaceId)) {
            agentToolRepository.findById(relation.getToolId()).ifPresent(tool -> codes.add(tool.getCode()));
        }
        return codes;
    }

    private AiViews.AgentSummary summary(Agent agent) {
        Integer publishedVersion = agentVersionRepository
                .findFirstByAgentIdAndStatusOrderByVersionDesc(agent.getId(), AgentVersion.Status.PUBLISHED)
                .map(AgentVersion::getVersion)
                .orElse(null);
        return AiViews.AgentSummary.from(agent, publishedVersion);
    }

    private AiViews.PromptDetail promptDetail(PromptVersion prompt) {
        return new AiViews.PromptDetail(AiViews.PromptView.from(prompt), prompt.getContent(),
                prompt.getCreatedBy(), prompt.getPublishedBy());
    }

    private AiViews.VersionDetail versionDetail(AgentVersion version, List<String> toolCodes) {
        return new AiViews.VersionDetail(AiViews.VersionSummary.from(version), version.getModelParams(),
                version.getInputSchema(), version.getOutputSchema(), toolCodes, version.getPublishedBy());
    }

    private void lockWorkspace(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
    }
}
