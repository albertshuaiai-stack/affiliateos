package com.affiliateos.backend.ai.application;

import java.util.UUID;

/**
 * Server-derived execution context for a tool handler. Never built from model
 * supplied values: workspace comes from the run, the actor is the task requester.
 */
public record ToolCallContext(
        UUID workspaceId,
        UUID taskId,
        UUID runId,
        UUID requestedBy,
        UUID agentVersionId,
        String callId,
        String toolCode
) {
}
