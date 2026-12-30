package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.automation.api.OutboxEvent;
import com.affiliateos.backend.automation.api.OutboxEventService;
import com.affiliateos.backend.integration.domain.IntegrationSyncRun;
import com.affiliateos.backend.integration.domain.SyncRunStatus;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Appends 4.11 outbox events through the 4.9 {@code OutboxEventService} in the
 * same transaction as the state change (design §9.4):
 * {@code integration.sync.requested} (dedupe syncRunId),
 * {@code integration.sync.completed} / {@code integration.sync.failed}
 * (dedupe syncRunId:completed|failed). Payloads contain IDs, counts and
 * status only — never credentials or raw provider responses.
 */
@Component
public class IntegrationOutboxPublisher {

    public static final String EVENT_SYNC_REQUESTED = "integration.sync.requested";
    public static final String EVENT_SYNC_COMPLETED = "integration.sync.completed";
    public static final String EVENT_SYNC_FAILED = "integration.sync.failed";

    private static final String AGGREGATE_TYPE = "INTEGRATION_SYNC_RUN";

    private final OutboxEventService outboxEventService;
    private final JsonMapper jsonMapper;

    public IntegrationOutboxPublisher(
            OutboxEventService outboxEventService,
            JsonMapper jsonMapper
    ) {
        this.outboxEventService = outboxEventService;
        this.jsonMapper = jsonMapper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publishSyncRequested(IntegrationSyncRun run) {
        Map<String, Object> payload = basePayload(run);
        append(
                EVENT_SYNC_REQUESTED,
                run,
                payload,
                run.getId().toString()
        );
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publishSyncFinished(IntegrationSyncRun run) {
        Map<String, Object> payload = basePayload(run);
        payload.put("status", run.getStatus().name());
        payload.put("itemsFetched", run.getItemsFetched());
        payload.put("itemsCreated", run.getItemsCreated());
        payload.put("itemsUpdated", run.getItemsUpdated());
        payload.put("itemsSkipped", run.getItemsSkipped());
        payload.put("itemsFailed", run.getItemsFailed());
        if (run.getErrorCode() != null) {
            payload.put("errorCode", run.getErrorCode());
        }
        boolean completed = run.getStatus() == SyncRunStatus.SUCCEEDED
                || run.getStatus() == SyncRunStatus.PARTIAL;
        String eventType = completed ? EVENT_SYNC_COMPLETED : EVENT_SYNC_FAILED;
        String dedupeKey = run.getId()
                + (completed ? ":completed" : ":failed");
        append(eventType, run, payload, dedupeKey);
    }

    private Map<String, Object> basePayload(IntegrationSyncRun run) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("syncRunId", run.getId().toString());
        if (run.getConnectionId() != null) {
            payload.put("connectionId", run.getConnectionId().toString());
        }
        if (run.getNetworkAccountId() != null) {
            payload.put("networkAccountId", run.getNetworkAccountId().toString());
        }
        payload.put("sourceModule", run.getSourceModule().name());
        return payload;
    }

    private void append(
            String eventType,
            IntegrationSyncRun run,
            Map<String, Object> payload,
            String dedupeKey
    ) {
        JsonNode payloadNode = jsonMapper.valueToTree(payload);
        outboxEventService.append(new OutboxEvent(
                eventType,
                run.getWorkspaceId(),
                AGGREGATE_TYPE,
                run.getId().toString(),
                payloadNode,
                dedupeKey
        ));
    }
}
