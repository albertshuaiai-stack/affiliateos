package com.affiliateos.backend.audit.application;

import java.util.Objects;
import java.util.UUID;

/**
 * Optional context for an audit record: actor type (USER / SYSTEM / AGENT),
 * the agent run that acted on behalf of the user (4.8), a correlation id for
 * request/event tracing, and the request origin (IP address, user agent).
 *
 * <p>All fields are optional. When {@code actorType} is null the audit log
 * falls back to its default ({@code USER} for successful records, {@code
 * SYSTEM} for failure/denied records without an actor).</p>
 */
public record AuditContext(
        String actorType,
        UUID agentRunId,
        String correlationId,
        String ipAddress,
        String userAgent
) {

    public static final String ACTOR_USER = "USER";
    public static final String ACTOR_SYSTEM = "SYSTEM";
    public static final String ACTOR_AGENT = "AGENT";

    public AuditContext {
        if (actorType != null
                && !ACTOR_USER.equals(actorType)
                && !ACTOR_SYSTEM.equals(actorType)
                && !ACTOR_AGENT.equals(actorType)) {
            throw new IllegalArgumentException(
                    "actorType must be one of USER, SYSTEM, AGENT"
            );
        }
        if (correlationId != null) {
            correlationId = correlationId.trim();
            if (correlationId.isEmpty() || correlationId.length() > 64) {
                throw new IllegalArgumentException(
                        "correlationId must contain between 1 and 64 characters"
                );
            }
        }
        if (ipAddress != null) {
            ipAddress = ipAddress.trim();
            if (ipAddress.isEmpty()) {
                ipAddress = null;
            }
        }
        if (userAgent != null) {
            userAgent = userAgent.trim();
            if (userAgent.isEmpty()) {
                userAgent = null;
            } else if (userAgent.length() > 1024) {
                throw new IllegalArgumentException(
                        "userAgent must contain at most 1024 characters"
                );
            }
        }
    }

    public static AuditContext none() {
        return new AuditContext(null, null, null, null, null);
    }

    public static AuditContext user(String ipAddress, String userAgent) {
        return new AuditContext(ACTOR_USER, null, null, ipAddress, userAgent);
    }

    public static AuditContext system(String correlationId) {
        return new AuditContext(ACTOR_SYSTEM, null, correlationId, null, null);
    }

    public static AuditContext agent(
            UUID agentRunId,
            UUID actorUserId,
            String correlationId
    ) {
        Objects.requireNonNull(agentRunId, "agentRunId");
        return new AuditContext(
                ACTOR_AGENT,
                agentRunId,
                correlationId,
                null,
                null
        );
    }

    public AuditContext withOrigin(String ipAddress, String userAgent) {
        return new AuditContext(
                actorType,
                agentRunId,
                correlationId,
                ipAddress,
                userAgent
        );
    }

    public AuditContext withCorrelationId(String value) {
        return new AuditContext(
                actorType,
                agentRunId,
                value,
                ipAddress,
                userAgent
        );
    }

    public AuditContext withActorType(String value) {
        return new AuditContext(
                value,
                agentRunId,
                correlationId,
                ipAddress,
                userAgent
        );
    }
}
