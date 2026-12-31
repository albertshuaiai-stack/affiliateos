package com.affiliateos.backend.ai.application;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Outbound port to the Python Agent runtime (4.8 §4.1 Java -> Python):
 * POST /internal/v1/runs (start/resume), /runs/{runId}/pause|resume|cancel.
 * The only implementation is HTTP + HMAC; tests substitute a stub.
 */
public interface AgentRuntimeClient {

    void startRun(RunStartCommand command);

    void cancelRun(UUID runId);

    void pauseRun(UUID runId);

    void resumeRun(UUID runId);

    /** Tool descriptor passed to the runtime; only run-safe classes are ever sent. */
    record ToolSpec(String code, String operationClass) {
    }

    record RunStartCommand(
            UUID runId,
            UUID taskId,
            UUID workspaceId,
            UUID agentVersionId,
            Map<String, Object> input,
            Map<String, Object> context,
            String promptText,
            String model,
            Map<String, Object> modelParams,
            List<ToolSpec> tools,
            int timeoutSeconds,
            Long maxTokens,
            BigDecimal maxCost
    ) {
    }

    /** Transport/HTTP failure from the runtime. errorCode is a run error code. */
    class AgentRuntimeUnavailableException extends RuntimeException {

        private final String errorCode;

        public AgentRuntimeUnavailableException(String errorCode, String message) {
            super(message);
            this.errorCode = errorCode;
        }

        public AgentRuntimeUnavailableException(String errorCode, String message, Throwable cause) {
            super(message, cause);
            this.errorCode = errorCode;
        }

        public String errorCode() {
            return errorCode;
        }
    }
}
