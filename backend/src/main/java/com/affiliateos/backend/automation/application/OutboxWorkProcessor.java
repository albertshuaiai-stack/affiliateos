package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.api.EventEnvelope;
import com.affiliateos.backend.automation.api.EventSubscriber;
import com.affiliateos.backend.automation.application.runtime.WorkItem;
import com.affiliateos.backend.automation.application.runtime.WorkOutcome;
import com.affiliateos.backend.automation.application.runtime.WorkProcessor;

import jakarta.annotation.PreDestroy;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Delivers an outbox event to every matching subscriber. R3: each subscriber call
 * runs on a bounded executor with a deadline taken from the claim lease; a slow
 * subscriber is interrupted/cancelled and reported as a retryable TIMEOUT so one
 * stuck consumer can never block the outbox loop indefinitely.
 */
@Component
public class OutboxWorkProcessor implements WorkProcessor {

    private static final int SUBSCRIBER_POOL_SIZE = 4;
    private static final int SUBSCRIBER_QUEUE_CAPACITY = 64;

    private final EventSubscriberRegistry subscriberRegistry;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final AtomicInteger subscriberThreadCounter = new AtomicInteger();
    private final ExecutorService subscriberExecutor = new ThreadPoolExecutor(
            SUBSCRIBER_POOL_SIZE, SUBSCRIBER_POOL_SIZE, 60L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(SUBSCRIBER_QUEUE_CAPACITY),
            runnable -> {
                Thread thread = new Thread(runnable,
                        "automation-outbox-subscriber-" + subscriberThreadCounter.incrementAndGet());
                thread.setDaemon(true);
                return thread;
            },
            new ThreadPoolExecutor.AbortPolicy());

    public OutboxWorkProcessor(
            EventSubscriberRegistry subscriberRegistry,
            JsonMapper jsonMapper,
            Clock clock
    ) {
        this.subscriberRegistry = subscriberRegistry;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Override
    public WorkOutcome process(WorkItem item) {
        JsonNode payload = item.input() == null ? jsonMapper.createObjectNode() : item.input();
        EventEnvelope envelope = new EventEnvelope(
                item.id(), item.type(), item.workspaceId(), payload, item.occurredAt());
        List<EventSubscriber> subscribers = subscriberRegistry.subscribersFor(item.type());
        for (EventSubscriber subscriber : subscribers) {
            long timeoutMillis = Long.MAX_VALUE;
            if (item.deadlineAt() != null) {
                Duration remaining = Duration.between(clock.instant(), item.deadlineAt());
                if (remaining.isNegative() || remaining.isZero()) {
                    return WorkOutcome.failure("TIMEOUT", true, "Event subscriber exceeded its deadline");
                }
                timeoutMillis = Math.max(1L, remaining.toMillis());
            }
            Future<?> future;
            try {
                future = subscriberExecutor.submit(() -> subscriber.handle(envelope));
            } catch (RejectedExecutionException exception) {
                return WorkOutcome.failure("TRANSIENT_FAILURE", true,
                        "Event subscriber capacity is exhausted");
            }
            try {
                if (timeoutMillis == Long.MAX_VALUE) {
                    future.get();
                } else {
                    future.get(timeoutMillis, TimeUnit.MILLISECONDS);
                }
            } catch (TimeoutException exception) {
                future.cancel(true);
                return WorkOutcome.failure("TIMEOUT", true, "Event subscriber exceeded its deadline");
            } catch (InterruptedException exception) {
                future.cancel(true);
                Thread.currentThread().interrupt();
                return WorkOutcome.failure("TRANSIENT_FAILURE", true, "Event subscriber delivery was interrupted");
            } catch (ExecutionException exception) {
                Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                return WorkOutcome.failure("TRANSIENT_FAILURE", true,
                        "Event subscriber failed (" + cause.getClass().getSimpleName() + ")");
            } catch (RuntimeException exception) {
                return WorkOutcome.failure("TRANSIENT_FAILURE", true,
                        "Event subscriber failed (" + exception.getClass().getSimpleName() + ")");
            }
        }
        return WorkOutcome.success(Map.of("subscribers", (long) subscribers.size()));
    }

    @PreDestroy
    public void close() {
        subscriberExecutor.shutdownNow();
    }
}
