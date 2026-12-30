package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.automation.api.EventEnvelope;
import com.affiliateos.backend.automation.api.EventSubscriber;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 4.9 outbox subscriber for {@code integration.sync.requested}: re-validates
 * the workspace/run from the payload and executes the queued run. The call is
 * idempotent — the executor only claims a run that is still QUEUED.
 */
@Component
public class IntegrationSyncRequestedSubscriber implements EventSubscriber {

    private static final Logger log =
            LoggerFactory.getLogger(IntegrationSyncRequestedSubscriber.class);

    private final SyncRunExecutor syncRunExecutor;
    private final JsonMapper jsonMapper;

    public IntegrationSyncRequestedSubscriber(
            SyncRunExecutor syncRunExecutor,
            JsonMapper jsonMapper
    ) {
        this.syncRunExecutor = syncRunExecutor;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public Set<String> eventTypes() {
        return Set.of(IntegrationOutboxPublisher.EVENT_SYNC_REQUESTED);
    }

    @Override
    public void handle(EventEnvelope event) {
        if (event == null || event.workspaceId() == null || event.payload() == null) {
            log.warn("Ignoring sync request event without workspace or payload");
            return;
        }
        Map<String, Object> payload;
        try {
            payload = jsonMapper.convertValue(
                    event.payload(),
                    new TypeReference<Map<String, Object>>() {
                    }
            );
        } catch (RuntimeException exception) {
            log.warn("Ignoring sync request event with malformed payload");
            return;
        }
        Object rawSyncRunId = payload == null ? null : payload.get("syncRunId");
        if (!(rawSyncRunId instanceof String syncRunIdText)) {
            log.warn("Ignoring sync request event without syncRunId");
            return;
        }
        UUID syncRunId;
        try {
            syncRunId = UUID.fromString(syncRunIdText);
        } catch (IllegalArgumentException exception) {
            log.warn("Ignoring sync request event with invalid syncRunId");
            return;
        }
        syncRunExecutor.execute(event.workspaceId(), syncRunId);
    }
}
