package com.affiliateos.backend.automation.infrastructure;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Inserts outbox events inside the caller's transaction. The partial unique
 * index uk_outbox_dedupe is requested explicitly through ON CONFLICT so a
 * dedupe collision never aborts the surrounding business transaction.
 */
@Repository
public class OutboxEventAppender {

    private static final String INSERT_DEDUPE = """
            INSERT INTO outbox_events
                (workspace_id, event_type, aggregate_type, aggregate_id, payload, dedupe_key)
            VALUES (:ws, :t, :at, :ai, CAST(:p AS jsonb), :dk)
            ON CONFLICT (workspace_id, event_type, dedupe_key) WHERE dedupe_key IS NOT NULL DO NOTHING
            RETURNING id
            """;

    private static final String INSERT_PLAIN = """
            INSERT INTO outbox_events
                (workspace_id, event_type, aggregate_type, aggregate_id, payload, dedupe_key)
            VALUES (:ws, :t, :at, :ai, CAST(:p AS jsonb), NULL)
            RETURNING id
            """;

    private static final String SELECT_EXISTING = """
            SELECT id FROM outbox_events
            WHERE workspace_id = :ws AND event_type = :t AND dedupe_key = :dk
            """;

    @PersistenceContext
    private EntityManager entityManager;

    public UUID insert(
            UUID workspaceId,
            String eventType,
            String aggregateType,
            String aggregateId,
            String payloadJson,
            String dedupeKey
    ) {
        if (dedupeKey == null) {
            Query query = entityManager.createNativeQuery(INSERT_PLAIN)
                    .setParameter("ws", workspaceId)
                    .setParameter("t", eventType)
                    .setParameter("at", aggregateType)
                    .setParameter("ai", aggregateId)
                    .setParameter("p", payloadJson);
            return toUuid(query.getSingleResult());
        }

        Query insert = entityManager.createNativeQuery(INSERT_DEDUPE)
                .setParameter("ws", workspaceId)
                .setParameter("t", eventType)
                .setParameter("at", aggregateType)
                .setParameter("ai", aggregateId)
                .setParameter("p", payloadJson)
                .setParameter("dk", dedupeKey);
        @SuppressWarnings("unchecked")
        List<Object> inserted = insert.getResultList();
        if (!inserted.isEmpty()) {
            return toUuid(inserted.get(0));
        }
        Object existing = entityManager.createNativeQuery(SELECT_EXISTING)
                .setParameter("ws", workspaceId)
                .setParameter("t", eventType)
                .setParameter("dk", dedupeKey)
                .getSingleResult();
        return toUuid(existing);
    }

    private static UUID toUuid(Object value) {
        if (value instanceof UUID uuid) {
            return uuid;
        }
        return UUID.fromString(String.valueOf(value));
    }
}
