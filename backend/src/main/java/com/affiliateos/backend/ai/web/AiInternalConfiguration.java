package com.affiliateos.backend.ai.web;

import com.affiliateos.backend.ai.application.AiInternalAuthService;
import com.affiliateos.backend.ai.application.AiInternalProperties;
import com.affiliateos.backend.ai.application.ToolGatewayService;
import com.affiliateos.backend.ai.application.ToolHandler;
import com.affiliateos.backend.ai.application.ToolHandlerRegistry;
import com.affiliateos.backend.ai.infrastructure.AgentApprovalRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunStepRepository;
import com.affiliateos.backend.ai.infrastructure.AgentTaskRepository;
import com.affiliateos.backend.ai.infrastructure.AgentToolRepository;
import com.affiliateos.backend.ai.infrastructure.AgentVersionRepository;
import com.affiliateos.backend.ai.infrastructure.AgentVersionToolRepository;
import com.affiliateos.backend.ai.infrastructure.PromptVersionRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import tools.jackson.databind.json.JsonMapper;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.util.List;

/**
 * 4.8.4 internal machine interface wiring. Everything is absent unless
 * affiliateos.ai.internal.enabled=true (default off), so a normal deployment
 * never exposes /internal/v1/**. The HMAC filter registration runs before the
 * Spring Security filter chain and applies only to /internal/v1/*.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "affiliateos.ai.internal", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(AiInternalProperties.class)
public class AiInternalConfiguration {

    @Bean
    public AiInternalAuthService aiInternalAuthService(AiInternalProperties properties, Clock clock) {
        return new AiInternalAuthService(properties, clock);
    }

    @Bean
    public ToolHandlerRegistry toolHandlerRegistry(List<ToolHandler> handlers) {
        return new ToolHandlerRegistry(handlers);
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
            PlatformTransactionManager transactionManager
    ) {
        return new ToolGatewayService(
                workspaceLookup, authorizationService, auditLogService,
                taskRepository, runRepository, stepRepository, approvalRepository,
                toolRepository, versionRepository, versionToolRepository, promptVersionRepository,
                handlerRegistry, properties, clock, transactionManager);
    }

    @Bean
    public AiInternalHmacFilter aiInternalHmacFilter(
            AiInternalAuthService authService,
            AiInternalProperties properties,
            JsonMapper jsonMapper
    ) {
        return new AiInternalHmacFilter(authService, properties, jsonMapper);
    }
}
