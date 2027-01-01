package com.affiliateos.backend.ai.application;

import java.util.Map;

/**
 * Controlled wrapper around an existing application service (4.8 §2 / §11-5).
 * Handlers run as the task requester inside the run's workspace; they never
 * accept workspace/user ids from the model and never touch 4.8 control tables.
 * Production handlers are thin adapters over business module application
 * services (own RBAC/locks/audits); 4.8.4 ships stub handlers for the first
 * run-safe tools, real wiring follows in 4.8.6.
 */
public interface ToolHandler {

    /** Matches agent_tools.handler_key (internal, never exposed to models). */
    String handlerKey();

    /** Domain permission the requesting user must still hold at call time. */
    default String requiredPermission() {
        return AiPermissions.RUN;
    }

    /**
     * False for explicit stub handlers (they throw AgentToolNotImplementedException
     * and runtime-spec marks them "supported": false). Real adapters return true.
     */
    default boolean implemented() {
        return true;
    }

    /**
     * Executes the tool and returns a JSON-compatible result map (sent to the
     * model; must not contain secrets). Exceptions should be validation or
     * domain exceptions (mapped by the gateway to a failed step / 4xx).
     */
    Map<String, Object> execute(ToolCallContext context, Map<String, Object> arguments);
}
