package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.domain.ScheduledJob;
import com.affiliateos.backend.automation.infrastructure.ScheduledJobRepository;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.UUID;

@Service
public class ScheduledJobCatalogService {

    private final WorkspaceLookup workspaceLookup;
    private final SystemTaskCatalog catalog;
    private final TaskHandlerRegistry handlerRegistry;
    private final ScheduledJobRepository scheduledJobRepository;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public ScheduledJobCatalogService(
            WorkspaceLookup workspaceLookup,
            SystemTaskCatalog catalog,
            TaskHandlerRegistry handlerRegistry,
            ScheduledJobRepository scheduledJobRepository,
            JsonMapper jsonMapper,
            Clock clock
    ) {
        this.workspaceLookup = workspaceLookup;
        this.catalog = catalog;
        this.handlerRegistry = handlerRegistry;
        this.scheduledJobRepository = scheduledJobRepository;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    /**
     * Idempotently registers the system catalog jobs for a workspace. Callers
     * must be in a read-write transaction; the workspace lock serializes
     * concurrent registration attempts.
     */
    @Transactional
    public int ensureJobsForWorkspace(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
        int created = 0;
        Instant now = clock.instant();
        for (SystemTaskCatalog.Definition definition : catalog.definitions()) {
            if (handlerRegistry.find(definition.taskType()).isEmpty()) {
                continue;
            }
            if (scheduledJobRepository.findByWorkspaceIdAndTaskKey(workspaceId, definition.taskKey()).isPresent()) {
                continue;
            }
            handlerRegistry.validateConfig(definition.taskType(), jsonMapper.valueToTree(definition.defaultConfig()));
            ZonedDateTime nextRun = CronExpression.parse(definition.cronExpression())
                    .next(now.atZone(ZoneId.of(definition.timezone())));
            Instant nextRunAt = nextRun == null ? null : nextRun.toInstant();
            ScheduledJob job = ScheduledJob.createCron(
                    workspaceId,
                    definition.taskKey(),
                    definition.taskType(),
                    definition.defaultConfig(),
                    definition.cronExpression(),
                    definition.timezone(),
                    definition.misfirePolicy(),
                    definition.catchUpLimit(),
                    nextRunAt,
                    null
            );
            scheduledJobRepository.saveAndFlush(job);
            created++;
        }
        return created;
    }
}
