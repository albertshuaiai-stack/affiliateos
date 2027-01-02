package com.affiliateos.backend.ai.web;

import com.affiliateos.backend.ai.application.AgentCallbackService;
import com.affiliateos.backend.ai.application.AiInternalProperties;
import com.affiliateos.backend.ai.application.AiMetrics;
import com.affiliateos.backend.ai.application.ToolGatewayService;
import com.affiliateos.backend.ai.application.ToolHandler;
import com.affiliateos.backend.ai.application.ToolHandlerRegistry;
import com.affiliateos.backend.ai.infrastructure.ActionPolicyRepository;
import com.affiliateos.backend.ai.infrastructure.AgentApprovalRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunStepRepository;
import com.affiliateos.backend.ai.infrastructure.AgentTaskRepository;
import com.affiliateos.backend.ai.infrastructure.AgentToolRepository;
import com.affiliateos.backend.ai.infrastructure.AgentVersionRepository;
import com.affiliateos.backend.ai.infrastructure.AgentVersionToolRepository;
import com.affiliateos.backend.ai.infrastructure.AiDecisionEventRepository;
import com.affiliateos.backend.ai.infrastructure.AiDecisionRepository;
import com.affiliateos.backend.ai.infrastructure.ModelUsageRecordRepository;
import com.affiliateos.backend.ai.infrastructure.PromptVersionRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.util.List;

/**
 * 4.8.4 internal machine interface wiring: controller, handler registry and
 * tool gateway exist only when affiliateos.ai.internal.enabled=true (default
 * off). The always-on HMAC filter (fail-closed when disabled) and the
 * properties bean live in AiInternalFilterConfiguration.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "affiliateos.ai.internal", name = "enabled", havingValue = "true")
public class AiInternalConfiguration {

    @Bean
    public ToolHandlerRegistry toolHandlerRegistry(List<ToolHandler> handlers) {
        return new ToolHandlerRegistry(handlers);
    }

    @Bean
    public AgentCallbackService agentCallbackService(
            WorkspaceLookup workspaceLookup,
            AuditLogService auditLogService,
            AgentTaskRepository taskRepository,
            AgentRunRepository runRepository,
            AgentRunStepRepository stepRepository,
            AgentVersionRepository versionRepository,
            ModelUsageRecordRepository usageRepository,
            ActionPolicyRepository actionPolicyRepository,
            AiDecisionRepository decisionRepository,
            AiDecisionEventRepository decisionEventRepository,
            Clock clock,
            AiMetrics metrics,
            PlatformTransactionManager transactionManager
    ) {
        return new AgentCallbackService(
                workspaceLookup, auditLogService, taskRepository, runRepository, stepRepository,
                versionRepository, usageRepository, actionPolicyRepository, decisionRepository,
                decisionEventRepository, clock, metrics, transactionManager);
    }

    @Bean
    public ToolGatewayService toolGatewayService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            AgentTaskRepository taskRepository,
            AgentRunRepository runRepository,
            AgentRunStepRepository stepRepository,
            AgentApprovalRepository approvalRepository,
            AgentToolRepository toolRepository,
            AgentVersionRepository versionRepository,
            AgentVersionToolRepository versionToolRepository,
            PromptVersionRepository promptVersionRepository,
            ToolHandlerRegistry handlerRegistry,
            AiInternalProperties properties,
            Clock clock,
            AiMetrics metrics,
            PlatformTransactionManager transactionManager
    ) {
        return new ToolGatewayService(
                workspaceLookup, authorizationService, auditLogService,
                taskRepository, runRepository, stepRepository, approvalRepository,
                toolRepository, versionRepository, versionToolRepository, promptVersionRepository,
                handlerRegistry, properties, clock, metrics, transactionManager);
    }
}
