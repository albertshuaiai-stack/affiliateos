package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.api.EventEnvelope;
import com.affiliateos.backend.automation.api.EventSubscriber;
import com.affiliateos.backend.automation.application.runtime.WorkItem;
import com.affiliateos.backend.automation.application.runtime.WorkOutcome;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class OutboxWorkProcessorTimeoutTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String EVENT_TYPE = "tracking.conversion.created";

    private static EventSubscriber subscriber(Runnable body) {
        return new EventSubscriber() {
            @Override
            public Set<String> eventTypes() {
                return Set.of(EVENT_TYPE);
            }

            @Override
            public void handle(EventEnvelope event) {
                body.run();
            }
        };
    }

    private static OutboxWorkProcessor processor(EventSubscriber subscriber) {
        return new OutboxWorkProcessor(new EventSubscriberRegistry(List.of(subscriber)), JSON, Clock.systemUTC());
    }

    private static WorkItem item(Instant deadline) {
        return new WorkItem(UUID.randomUUID(), UUID.randomUUID(), EVENT_TYPE, 1, 8, null, deadline,
                JSON.createObjectNode().put("conversionId", "c-1"), Instant.now());
    }

    @Test
    void slowSubscriberIsCancelledAtDeadlineAndReportedAsRetryableTimeout() {
        AtomicInteger invocations = new AtomicInteger();
        EventSubscriber slow = subscriber(() -> {
            invocations.incrementAndGet();
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted");
            }
        });
        OutboxWorkProcessor processor = processor(slow);
        try {
            long start = System.nanoTime();
            WorkOutcome outcome = processor.process(item(Instant.now().plusMillis(250)));
            long elapsedMillis = (System.nanoTime() - start) / 1_000_000;
            assertEquals(WorkOutcome.OutcomeKind.FAILED, outcome.kind());
            assertEquals("TIMEOUT", outcome.errorCode());
            assertTrue(outcome.retryable());
            assertTrue(elapsedMillis < 3_000, "subscriber must be bounded by its deadline; elapsed=" + elapsedMillis);
            assertEquals(1, invocations.get());
        } finally {
            processor.close();
        }
    }

    @Test
    void fastSubscriberSucceedsAndExpiredDeadlineShortCircuits() {
        AtomicInteger invocations = new AtomicInteger();
        OutboxWorkProcessor processor = processor(subscriber(invocations::incrementAndGet));
        try {
            WorkOutcome ok = processor.process(item(Instant.now().plusSeconds(30)));
            assertEquals(WorkOutcome.OutcomeKind.SUCCEEDED, ok.kind());
            assertEquals(1L, ok.outputSummary().get("subscribers"));
            assertEquals(1, invocations.get());

            WorkOutcome expired = processor.process(item(Instant.now().minusSeconds(1)));
            assertEquals(WorkOutcome.OutcomeKind.FAILED, expired.kind());
            assertEquals("TIMEOUT", expired.errorCode());
            assertTrue(expired.retryable());
            assertEquals(1, invocations.get());
        } finally {
            processor.close();
        }
    }

    @Test
    void subscriberFailureIsRetryableAndHasNoSubscriberForUnknownEvent() {
        OutboxWorkProcessor failing = processor(subscriber(() -> {
            throw new IllegalStateException("downstream unavailable");
        }));
        try {
            WorkOutcome outcome = failing.process(item(Instant.now().plusSeconds(30)));
            assertEquals(WorkOutcome.OutcomeKind.FAILED, outcome.kind());
            assertEquals("TRANSIENT_FAILURE", outcome.errorCode());
            assertTrue(outcome.retryable());
            assertTrue(outcome.errorSummary().contains("downstream unavailable") == false);
            assertTrue(outcome.errorSummary().contains("IllegalStateException"));
        } finally {
            failing.close();
        }
        OutboxWorkProcessor empty = new OutboxWorkProcessor(new EventSubscriberRegistry(List.of()), JSON,
                Clock.systemUTC());
        try {
            WorkItem unknown = new WorkItem(UUID.randomUUID(), UUID.randomUUID(), "unknown.event.type", 1, 8,
                    null, Instant.now().plusSeconds(30), JSON.createObjectNode(), Instant.now());
            WorkOutcome outcome = empty.process(unknown);
            assertEquals(WorkOutcome.OutcomeKind.SUCCEEDED, outcome.kind());
            assertEquals(0L, outcome.outputSummary().get("subscribers"));
        } finally {
            empty.close();
        }
    }
}
