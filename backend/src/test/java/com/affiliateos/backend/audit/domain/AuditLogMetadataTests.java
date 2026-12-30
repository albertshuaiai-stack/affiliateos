package com.affiliateos.backend.audit.domain;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditLogMetadataTests {

    private static final UUID ACTOR = UUID.randomUUID();
    private static final UUID WORKSPACE = UUID.randomUUID();

    @Test
    void successfulRecordDefaultsToSuccessOutcomeAndUserActorType() {
        AuditLog log = AuditLog.successful(
                ACTOR,
                WORKSPACE,
                "WORKSPACE_MEMBER_SUSPENDED",
                "WORKSPACE_MEMBERSHIP",
                UUID.randomUUID().toString(),
                Map.of("targetUserId", ACTOR.toString())
        );
        assertEquals("SUCCESS", log.getOutcome());
        assertEquals("USER", log.getActorType());
        assertEquals("WORKSPACE_MEMBER_SUSPENDED", log.getAction());
    }

    @Test
    void failureAndDeniedRecordsKeepOutcomeAndDeriveActorType() {
        AuditLog failure = AuditLog.failure(
                ACTOR,
                WORKSPACE,
                "LOGIN_FAILED",
                "USER",
                ACTOR.toString(),
                Map.of("reasonCode", "BAD_PASSWORD")
        );
        assertEquals("FAILURE", failure.getOutcome());
        assertEquals("USER", failure.getActorType());

        AuditLog denied = AuditLog.denied(
                null,
                WORKSPACE,
                "WORKSPACE_ACCESS_DENIED",
                "AUDIT_LOG",
                null,
                Map.of()
        );
        assertEquals("DENIED", denied.getOutcome());
        assertEquals("SYSTEM", denied.getActorType());

        AuditLog agent = AuditLog.failure(
                ACTOR,
                WORKSPACE,
                "AGENT_APPROVAL_REJECTED",
                "AGENT_TASK",
                UUID.randomUUID().toString(),
                Map.of("agentId", "agent-1"),
                "AGENT",
                UUID.randomUUID(),
                "corr-1",
                "203.0.113.10",
                "test-agent"
        );
        assertEquals("AGENT", agent.getActorType());
        assertEquals("203.0.113.10", agent.getIpAddress());
        assertEquals("corr-1", agent.getCorrelationId());
        assertEquals("test-agent", agent.getUserAgent());
    }

    @Test
    void rejectsSensitiveMetadataKeys() {
        List<String> forbidden = List.of(
                "password",
                "passwordHash",
                "token",
                "accessToken",
                "refreshToken",
                "access_token",
                "apiKey",
                "api_key",
                "secret",
                "clientSecret",
                "email",
                "userEmail",
                "authorization",
                "cookie",
                "privateKey",
                "invitationToken",
                "webhookToken",
                "ciphertext",
                "credentials"
        );
        for (String key : forbidden) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> AuditLog.successful(
                            ACTOR,
                            WORKSPACE,
                            "TEST_ACTION",
                            "TEST",
                            "id-1",
                            Map.of(key, "value")
                    ),
                    "expected key rejected: " + key
            );
        }
        Map<String, Object> nested = Map.of(
                "details",
                Map.of("email", "user@example.test")
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> AuditLog.successful(
                        ACTOR,
                        WORKSPACE,
                        "TEST_ACTION",
                        "TEST",
                        "id-1",
                        nested
                )
        );
    }

    @Test
    void allowsExistingNonSecretMetadataKeys() {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("targetUserId", ACTOR.toString());
        metadata.put("rolesBefore", List.of("MEMBER"));
        metadata.put("rolesAfter", List.of("ADMIN", "MEMBER"));
        metadata.put("credentialVersion", 2);
        metadata.put("credentialKind", "OAUTH_TOKEN");
        metadata.put("tokenVersion", 3);
        metadata.put("providerCode", "google_ads");
        metadata.put("externalAccountId", "111-222");
        metadata.put("details", Map.of("source", "test", "count", 2));
        metadata.put("flag", true);
        metadata.put("score", 1.5);

        AuditLog log = AuditLog.successful(
                ACTOR,
                WORKSPACE,
                "TEST_ACTION",
                "TEST",
                "id-1",
                metadata
        );
        assertEquals(metadata, log.getMetadata());
    }

    @Test
    void rejectsOversizedStringValuesAndDeepNesting() {
        assertThrows(
                IllegalArgumentException.class,
                () -> AuditLog.successful(
                        ACTOR,
                        WORKSPACE,
                        "TEST_ACTION",
                        "TEST",
                        "id-1",
                        Map.of("note", "x".repeat(501))
                )
        );

        Map<String, Object> deep = new LinkedHashMap<>();
        Map<String, Object> current = deep;
        for (int i = 0; i < 10; i++) {
            Map<String, Object> next = new LinkedHashMap<>();
            current.put("level" + i, next);
            current = next;
        }
        assertThrows(
                IllegalArgumentException.class,
                () -> AuditLog.successful(
                        ACTOR,
                        WORKSPACE,
                        "TEST_ACTION",
                        "TEST",
                        "id-1",
                        deep
                )
        );
    }

    @Test
    void rejectsUnsupportedOrNonFiniteMetadataValues() {
        assertThrows(
                IllegalArgumentException.class,
                () -> AuditLog.successful(
                        ACTOR,
                        WORKSPACE,
                        "TEST_ACTION",
                        "TEST",
                        "id-1",
                        Map.of("counter", new AtomicInteger(1))
                )
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> AuditLog.successful(
                        ACTOR,
                        WORKSPACE,
                        "TEST_ACTION",
                        "TEST",
                        "id-1",
                        Map.of("value", Double.NaN)
                )
        );
        AuditLog accepted = AuditLog.successful(
                ACTOR,
                WORKSPACE,
                "TEST_ACTION",
                "TEST",
                "id-1",
                Map.of("list", new ArrayList<>(List.of(1, 2)))
        );
        assertThrows(
                UnsupportedOperationException.class,
                () -> ((List<Object>) accepted.getMetadata().get("list")).add("x")
        );
    }

    @Test
    void rejectsInvalidContextValues() {
        assertThrows(
                IllegalArgumentException.class,
                () -> AuditLog.successful(
                        ACTOR,
                        WORKSPACE,
                        "TEST_ACTION",
                        "TEST",
                        "id-1",
                        Map.of(),
                        "ROBOT",
                        null,
                        null,
                        null,
                        null
                )
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> AuditLog.successful(
                        ACTOR,
                        WORKSPACE,
                        "TEST_ACTION",
                        "TEST",
                        "id-1",
                        Map.of(),
                        "AGENT",
                        null,
                        "c".repeat(65),
                        null,
                        null
                )
        );
        assertTrue(
                AuditLog.successful(
                        ACTOR,
                        WORKSPACE,
                        "TEST_ACTION",
                        "TEST",
                        "id-1",
                        Map.of(),
                        "agent",
                        null,
                        "corr",
                        null,
                        null
                ).getActorType().equals("AGENT")
        );
    }
}
