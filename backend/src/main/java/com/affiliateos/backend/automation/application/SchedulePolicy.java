package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.domain.ScheduledJob;

import org.springframework.scheduling.support.CronExpression;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure cron materialization planning: normal due occurrences are triggered as
 * scheduled; overdue jobs follow the job's misfire policy (SKIP/RUN_ONCE/CATCH_UP).
 */
public final class SchedulePolicy {

    public record Plan(List<Instant> triggers, Instant nextRunAt) {
    }

    private SchedulePolicy() {
    }

    public static Plan planCron(ScheduledJob job, Instant now, Duration misfireGrace) {
        ZoneId zone = ZoneId.of(job.getTimezone());
        CronExpression cron = CronExpression.parse(job.getCronExpression());
        Instant next = job.getNextRunAt();
        Instant afterNow = nextAfter(cron, zone, now);
        if (next == null) {
            return new Plan(List.of(), afterNow);
        }
        List<Instant> due = new ArrayList<>();
        Instant cursor = next;
        int guard = 0;
        while (cursor != null && !cursor.isAfter(now) && guard < 10_000) {
            due.add(cursor);
            cursor = nextAfter(cron, zone, cursor);
            guard++;
        }
        if (due.isEmpty()) {
            return new Plan(List.of(), afterNow == null ? next : afterNow);
        }
        List<Instant> triggers;
        if (Duration.between(due.get(0), now).compareTo(misfireGrace) <= 0) {
            triggers = due;
        } else {
            triggers = switch (job.getMisfirePolicy()) {
                case SKIP -> List.of();
                case RUN_ONCE -> List.of(due.get(due.size() - 1));
                case CATCH_UP -> due.subList(0, Math.min(job.getCatchUpLimit(), due.size()));
            };
        }
        return new Plan(List.copyOf(triggers), afterNow == null ? due.get(due.size() - 1) : afterNow);
    }

    private static Instant nextAfter(CronExpression cron, ZoneId zone, Instant instant) {
        ZonedDateTime next = cron.next(instant.atZone(zone));
        return next == null ? null : next.toInstant();
    }
}
