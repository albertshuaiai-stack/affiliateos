package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/**
 * Stable error contracts for the 4.8 control plane (design 4.8 §4.2). Each
 * exception implements ErrorCodeCarrier so the platform ApiExceptionHandler
 * renders ProblemDetail + code + no-store consistently.
 */
public final class AiExceptions {

    private AiExceptions() {
    }

    public static class AgentNotFoundException extends RuntimeException implements ErrorCodeCarrier {
        public AgentNotFoundException() {
            super("The agent was not found.");
        }

        @Override
        public String code() {
            return "AGENT_NOT_FOUND";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.NOT_FOUND;
        }

        @Override
        public String title() {
            return "Agent not found";
        }
    }

    public static class AgentVersionNotFoundException extends RuntimeException implements ErrorCodeCarrier {
        public AgentVersionNotFoundException() {
            super("The agent version was not found.");
        }

        @Override
        public String code() {
            return "AGENT_VERSION_NOT_FOUND";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.NOT_FOUND;
        }

        @Override
        public String title() {
            return "Agent version not found";
        }
    }

    public static class AgentTaskNotFoundException extends RuntimeException implements ErrorCodeCarrier {
        public AgentTaskNotFoundException() {
            super("The agent task was not found.");
        }

        @Override
        public String code() {
            return "AGENT_TASK_NOT_FOUND";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.NOT_FOUND;
        }

        @Override
        public String title() {
            return "Agent task not found";
        }
    }

    public static class AgentRunNotFoundException extends RuntimeException implements ErrorCodeCarrier {
        public AgentRunNotFoundException() {
            super("The agent run was not found.");
        }

        @Override
        public String code() {
            return "AGENT_RUN_NOT_FOUND";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.NOT_FOUND;
        }

        @Override
        public String title() {
            return "Agent run not found";
        }
    }

    public static class AgentApprovalNotFoundException extends RuntimeException implements ErrorCodeCarrier {
        public AgentApprovalNotFoundException() {
            super("The agent approval was not found.");
        }

        @Override
        public String code() {
            return "AGENT_APPROVAL_NOT_FOUND";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.NOT_FOUND;
        }

        @Override
        public String title() {
            return "Agent approval not found";
        }
    }

    public static class PromptVersionNotFoundException extends RuntimeException implements ErrorCodeCarrier {
        public PromptVersionNotFoundException() {
            super("The prompt version was not found.");
        }

        @Override
        public String code() {
            return "PROMPT_VERSION_NOT_FOUND";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.NOT_FOUND;
        }

        @Override
        public String title() {
            return "Prompt version not found";
        }
    }

    public static class InvalidAgentStateException extends RuntimeException implements ErrorCodeCarrier {
        public InvalidAgentStateException(String message) {
            super(message);
        }

        @Override
        public String code() {
            return "INVALID_AGENT_STATE";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.CONFLICT;
        }

        @Override
        public String title() {
            return "Invalid agent state";
        }
    }

    public static class InvalidAgentTaskStateException extends RuntimeException implements ErrorCodeCarrier {
        public InvalidAgentTaskStateException(String message) {
            super(message);
        }

        @Override
        public String code() {
            return "INVALID_AGENT_TASK_STATE";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.CONFLICT;
        }

        @Override
        public String title() {
            return "Invalid agent task state";
        }
    }

    public static class AgentApprovalNotAvailableException extends RuntimeException implements ErrorCodeCarrier {
        private final String code;

        public AgentApprovalNotAvailableException(String code, String message) {
            super(message);
            this.code = code;
        }

        public static AgentApprovalNotAvailableException expired() {
            return new AgentApprovalNotAvailableException(
                    "AGENT_APPROVAL_EXPIRED", "The approval has expired.");
        }

        public static AgentApprovalNotAvailableException notAvailable(String message) {
            return new AgentApprovalNotAvailableException("AGENT_APPROVAL_NOT_AVAILABLE", message);
        }

        @Override
        public String code() {
            return code;
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.CONFLICT;
        }

        @Override
        public String title() {
            return "Approval not available";
        }
    }

    public static class AgentValidationException extends RuntimeException implements ErrorCodeCarrier {
        public AgentValidationException(String message) {
            super(message);
        }

        @Override
        public String code() {
            return "VALIDATION_FAILED";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.BAD_REQUEST;
        }

        @Override
        public String title() {
            return "Validation failed";
        }
    }

    public static class AgentDataConflictException extends RuntimeException implements ErrorCodeCarrier {
        public AgentDataConflictException(String message) {
            super(message);
        }

        @Override
        public String code() {
            return "DATA_CONFLICT";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.CONFLICT;
        }

        @Override
        public String title() {
            return "Data conflict";
        }
    }

    public static class IdempotencyKeyConflictException extends RuntimeException implements ErrorCodeCarrier {
        public IdempotencyKeyConflictException() {
            super("The idempotency key was already used with a different payload.");
        }

        @Override
        public String code() {
            return "IDEMPOTENCY_KEY_CONFLICT";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.CONFLICT;
        }

        @Override
        public String title() {
            return "Idempotency key conflict";
        }
    }

    /** Tool not in the version whitelist, not run-safe, or caller lacks the required permission. */
    public static class AgentToolNotAllowedException extends RuntimeException implements ErrorCodeCarrier {
        public AgentToolNotAllowedException() {
            super("The tool call is not allowed.");
        }

        public AgentToolNotAllowedException(String message) {
            super(message);
        }

        @Override
        public String code() {
            return "AGENT_TOOL_NOT_ALLOWED";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.FORBIDDEN;
        }

        @Override
        public String title() {
            return "Tool not allowed";
        }
    }

    /** Internal machine-interface error: unknown tool code / unregistered handler. */
    public static class AgentToolNotFoundException extends RuntimeException implements ErrorCodeCarrier {
        public AgentToolNotFoundException() {
            super("The tool was not found.");
        }

        @Override
        public String code() {
            return "AGENT_TOOL_NOT_FOUND";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.NOT_FOUND;
        }

        @Override
        public String title() {
            return "Tool not found";
        }
    }

    /** Tool arguments failed JSON-Schema / business validation (400 VALIDATION_FAILED). */
    public static class AgentToolValidationException extends RuntimeException implements ErrorCodeCarrier {
        public AgentToolValidationException(String message) {
            super(message);
        }

        @Override
        public String code() {
            return "VALIDATION_FAILED";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.BAD_REQUEST;
        }

        @Override
        public String title() {
            return "Validation failed";
        }
    }

    /** Callback status differs from the run's already-terminal status (4.8.5; 409). */
    public static class AgentRunStateConflictException extends RuntimeException implements ErrorCodeCarrier {
        public AgentRunStateConflictException() {
            super("The run already reached a different terminal status.");
        }

        @Override
        public String code() {
            return "AGENT_RUN_STATE_CONFLICT";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.CONFLICT;
        }

        @Override
        public String title() {
            return "Run state conflict";
        }
    }

    /** Tool handler exists but is an explicit stub (4.8.4 content stubs; real wiring in 4.8.6). */
    public static class AgentToolNotImplementedException extends RuntimeException implements ErrorCodeCarrier {
        public AgentToolNotImplementedException() {
            super("The tool is registered but not implemented yet.");
        }

        @Override
        public String code() {
            return "AGENT_TOOL_NOT_IMPLEMENTED";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.NOT_IMPLEMENTED;
        }

        @Override
        public String title() {
            return "Tool not implemented";
        }
    }

    /** 4.8.7 Decision domain: decision not found (also used for cross-workspace ids). */
    public static class AiDecisionNotFoundException extends RuntimeException implements ErrorCodeCarrier {
        public AiDecisionNotFoundException() {
            super("The decision was not found.");
        }

        @Override
        public String code() {
            return "AI_DECISION_NOT_FOUND";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.NOT_FOUND;
        }

        @Override
        public String title() {
            return "AI decision not found";
        }
    }

    /** 4.8.7 Decision domain: status does not allow the requested transition. */
    public static class InvalidAiDecisionStateException extends RuntimeException implements ErrorCodeCarrier {
        public InvalidAiDecisionStateException() {
            super("The decision status does not allow this operation.");
        }

        @Override
        public String code() {
            return "INVALID_AI_DECISION_STATE";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.CONFLICT;
        }

        @Override
        public String title() {
            return "Invalid AI decision state";
        }
    }

    /** 4.8.7 Decision domain: four-eyes - the requester cannot accept/reject their own decision. */
    public static class AiDecisionSelfApprovalException extends RuntimeException implements ErrorCodeCarrier {
        public AiDecisionSelfApprovalException() {
            super("The requester cannot accept or reject their own decision.");
        }

        @Override
        public String code() {
            return "AI_DECISION_SELF_APPROVAL_FORBIDDEN";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.FORBIDDEN;
        }

        @Override
        public String title() {
            return "AI decision self-approval forbidden";
        }
    }

    /** Unexpected handler failure; rendered as a generic 500 (no internals leaked). */
    public static class AgentToolExecutionException extends RuntimeException implements ErrorCodeCarrier {
        public AgentToolExecutionException() {
            super("The tool call failed.");
        }

        @Override
        public String code() {
            return "INTERNAL_SERVER_ERROR";
        }

        @Override
        public HttpStatusCode status() {
            return HttpStatus.INTERNAL_SERVER_ERROR;
        }

        @Override
        public String title() {
            return "Internal server error";
        }
    }
}
