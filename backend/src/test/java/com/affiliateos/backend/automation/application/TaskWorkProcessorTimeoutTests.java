package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.api.TaskContext;
import com.affiliateos.backend.automation.api.TaskDescriptor;
import com.affiliateos.backend.automation.api.TaskHandler;
import com.affiliateos.backend.automation.api.TaskResult;
import com.affiliateos.backend.automation.application.runtime.WorkItem;
import com.affiliateos.backend.automation.application.runtime.WorkOutcome;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class TaskWorkProcessorTimeoutTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static TaskHandler handler(String taskType, Runnable body) {
        return new TaskHandler() {
            @Override
            public TaskDescriptor descriptor() {
                return new TaskDescriptor(taskType, "Test handler", true, 3, Duration.ofSeconds(30));
            }

            @Override
            public TaskResult execute(TaskContext context) {
                body.run();
                return TaskResult.success(JSON.createObjectNode());
            }
        };
    }

    @Test
    void hungHandlerIsCancelledAtDeadlineAndReportedAsRetryableTimeout() {
        TaskHandler hung = handler("test.hung", () -> {
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted");
            }
        });
        TaskWorkProcessor processor = new TaskWorkProcessor(
                new TaskHandlerRegistry(List.of(hung)), JSON, Clock.systemUTC());
        try {
            Instant deadline = Instant.now().plusMillis(250);
            WorkItem item = new WorkItem(UUID.randomUUID(), UUID.randomUUID(), "test.hung", 1, 3,
                    "k-hung", deadline, JSON.createObjectNode(), Instant.now());
            long start = System.nanoTime();
            WorkOutcome outcome = processor.process(item);
            long elapsedMillis = (System.nanoTime() - start) / 1_000_000;
            assertEquals(WorkOutcome.OutcomeKind.FAILED, outcome.kind());
            assertEquals("TIMEOUT", outcome.errorCode());
            assertTrue(outcome.retryable());
            assertTrue(elapsedMillis < 3_000, "processor must return at the deadline; elapsed=" + elapsedMillis);
        } finally {
            processor.close();
        }
    }

    @Test
    void expiredDeadlineReturnsTimeoutWithoutInvokingHandler() {
        AtomicInteger calls = new AtomicInteger();
        TaskHandler handler = handler("test.expired", calls::incrementAndGet);
        TaskWorkProcessor processor = new TaskWorkProcessor(
                new TaskHandlerRegistry(List.of(handler)), JSON, Clock.systemUTC());
        try {
            WorkItem item = new WorkItem(UUID.randomUUID(), UUID.randomUUID(), "test.expired", 1, 3,
                    "k-expired", Instant.now().minusSeconds(1), JSON.createObjectNode(), Instant.now());
            WorkOutcome outcome = processor.process(item);
            assertEquals(WorkOutcome.OutcomeKind.FAILED, outcome.kind());
            assertEquals("TIMEOUT", outcome.errorCode());
            assertTrue(outcome.retryable());
            assertEquals(0, calls.get());
        } finally {
            processor.close();
        }
    }

    @Test
    void handlerReturningNullIsUnexpectedFailure() {
        TaskHandler nullResult = new TaskHandler() {
            @Override
            public TaskDescriptor descriptor() {
                return new TaskDescriptor("test.null_result", "Test handler", true, 3, Duration.ofSeconds(30));
            }

            @Override
            public TaskResult execute(TaskContext context) {
                return null;
            }
        };
        TaskWorkProcessor processor = new TaskWorkProcessor(
                new TaskHandlerRegistry(List.of(nullResult)), JSON, Clock.systemUTC());
        try {
            WorkItem item = new WorkItem(UUID.randomUUID(), UUID.randomUUID(), "test.null_result", 1, 3,
                    "k-null", Instant.now().plusSeconds(30), JSON.createObjectNode(), Instant.now());
            WorkOutcome outcome = processor.process(item);
            assertEquals(WorkOutcome.OutcomeKind.FAILED, outcome.kind());
            assertEquals("HANDLER_UNEXPECTED", outcome.errorCode());
            assertFalse(outcome.retryable());
        } finally {
            processor.close();
        }
    }
}
