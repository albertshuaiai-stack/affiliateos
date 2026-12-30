package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.domain.MisfirePolicy;
import com.affiliateos.backend.automation.domain.ScheduledJob;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SchedulePolicyTests {

    private static final Duration GRACE = Duration.ofSeconds(60);

    private static ScheduledJob hourlyJob(MisfirePolicy policy, int catchUp, Instant nextRunAt) {
        return ScheduledJob.createCron(
                UUID.randomUUID(), "sys.test", "test.unit", Map.of(), "0 0 * * * *", "UTC",
                policy, catchUp, nextRunAt, null);
    }

    @Test
    void normalDueOccurrenceIsTriggered() {
        Instant now = Instant.parse("2026-01-01T10:00:05Z");
        Instant nextRunAt = Instant.parse("2026-01-01T10:00:00Z");
        SchedulePolicy.Plan plan = SchedulePolicy.planCron(hourlyJob(MisfirePolicy.SKIP, 1, nextRunAt), now, GRACE);
        assertEquals(java.util.List.of(nextRunAt), plan.triggers());
        assertEquals(Instant.parse("2026-01-01T11:00:00Z"), plan.nextRunAt());
    }

    @Test
    void misfireSkipDropsMissedOccurrences() {
        Instant now = Instant.parse("2026-01-01T13:30:00Z");
        Instant nextRunAt = Instant.parse("2026-01-01T10:00:00Z");
        SchedulePolicy.Plan plan = SchedulePolicy.planCron(hourlyJob(MisfirePolicy.SKIP, 1, nextRunAt), now, GRACE);
        assertTrue(plan.triggers().isEmpty());
        assertEquals(Instant.parse("2026-01-01T14:00:00Z"), plan.nextRunAt());
    }

    @Test
    void misfireRunOnceTriggersLatestDueOccurrence() {
        Instant now = Instant.parse("2026-01-01T13:30:00Z");
        Instant nextRunAt = Instant.parse("2026-01-01T10:00:00Z");
        SchedulePolicy.Plan plan = SchedulePolicy.planCron(hourlyJob(MisfirePolicy.RUN_ONCE, 1, nextRunAt), now, GRACE);
        assertEquals(java.util.List.of(Instant.parse("2026-01-01T13:00:00Z")), plan.triggers());
        assertEquals(Instant.parse("2026-01-01T14:00:00Z"), plan.nextRunAt());
    }

    @Test
    void misfireCatchUpTriggersOldestOccurrencesUpToLimit() {
        Instant now = Instant.parse("2026-01-01T13:30:00Z");
        Instant nextRunAt = Instant.parse("2026-01-01T10:00:00Z");
        SchedulePolicy.Plan plan = SchedulePolicy.planCron(hourlyJob(MisfirePolicy.CATCH_UP, 2, nextRunAt), now, GRACE);
        assertEquals(java.util.List.of(
                Instant.parse("2026-01-01T10:00:00Z"),
                Instant.parse("2026-01-01T11:00:00Z")
        ), plan.triggers());
        assertEquals(Instant.parse("2026-01-01T14:00:00Z"), plan.nextRunAt());
    }

    @Test
    void cronRespectsConfiguredTimezone() {
        Instant now = Instant.parse("2026-01-01T00:30:00Z");
        ScheduledJob job = ScheduledJob.createCron(
                UUID.randomUUID(), "sys.test", "test.unit", Map.of(), "0 0 9 * * *", "Asia/Shanghai",
                MisfirePolicy.SKIP, 1, Instant.parse("2026-01-02T01:00:00Z"), null);
        SchedulePolicy.Plan plan = SchedulePolicy.planCron(job, now, GRACE);
        assertTrue(plan.triggers().isEmpty());
        assertEquals(Instant.parse("2026-01-01T01:00:00Z"), plan.nextRunAt());
    }
}
