package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.api.EventEnvelope;
import com.affiliateos.backend.automation.api.EventSubscriber;
import com.affiliateos.backend.automation.api.OutboxEvent;
import com.affiliateos.backend.automation.api.OutboxEventService;
import com.affiliateos.backend.automation.application.runtime.WorkerRuntime;
import com.affiliateos.backend.automation.domain.OutboxEventRecord;
import com.affiliateos.backend.automation.domain.OutboxEventStatus;
import com.affiliateos.backend.automation.infrastructure.OutboxEventRepository;
import com.affiliateos.backend.automation.support.MutableClock;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "management.health.redis.enabled=false",
        "affiliateos.automation.worker.jitter-ratio=0",
        "affiliateos.automation.worker.lease=PT1S",
        "affiliateos.automation.worker.batch-size=20",
        "affiliateos.automation.worker.outbox-backoff-base=PT5S",
        "affiliateos.automation.worker.outbox-backoff-cap=PT600S"
})
@Testcontainers
class OutboxServicePostgresIntegrationTests {

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_test")
                    .withUsername("affiliateos_test")
                    .withPassword("affiliateos_test")
                    .withInitScript("db/init/create-affiliateos-app-role.sql");

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @TestConfiguration
    static class SubscriberConfiguration {
        @Bean
        RecordingSubscriber recordingSubscriber() {
            return new RecordingSubscriber();
        }

        @Bean
        FailingSubscriber failingSubscriber() {
            return new FailingSubscriber();
        }
    }

    static class RecordingSubscriber implements EventSubscriber {
        static final CopyOnWriteArrayList<EventEnvelope> RECEIVED = new CopyOnWriteArrayList<>();

        @Override
        public Set<String> eventTypes() {
            return Set.of("tracking.conversion.created", "tracking.conversion.status_changed");
        }

        @Override
        public void handle(EventEnvelope event) {
            RECEIVED.add(event);
        }
    }

    static class FailingSubscriber implements EventSubscriber {
        static final AtomicInteger FAILURES_REMAINING = new AtomicInteger(0);

        @Override
        public Set<String> eventTypes() {
            return Set.of("tracking.conversion.created");
        }

        @Override
        public void handle(EventEnvelope event) {
            if (FAILURES_REMAINING.getAndUpdate(value -> value > 0 ? value - 1 : 0) > 0) {
                throw new IllegalStateException("subscriber unavailable");
            }
        }
    }

    @Autowired
    private OutboxEventService outboxEventService;

    @Autowired
    private OutboxQueueAdapter adapter;

    @Autowired
    private OutboxWorkProcessor processor;

    @Autowired
    private AutomationWorkerProperties properties;

    @Autowired
    private OutboxEventRepository repository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    private MutableClock clock;
    private TransactionTemplate tx;
    private Workspace workspace;

    @BeforeEach
    void setUp() {
        RecordingSubscriber.RECEIVED.clear();
        FailingSubscriber.FAILURES_REMAINING.set(0);
        clock = new MutableClock(Instant.now().plusSeconds(2).truncatedTo(ChronoUnit.MILLIS));
        tx = new TransactionTemplate(transactionManager);
        jdbcTemplate.update("DELETE FROM outbox_events");
        workspace = workspaceRepository.saveAndFlush(
                new Workspace("Outbox " + UUID.randomUUID(), "outbox-" + UUID.randomUUID()));
    }

    @AfterEach
    void tearDown() {
        FailingSubscriber.FAILURES_REMAINING.set(0);
    }

    private WorkerRuntime runtime(String workerId) {
        return new WorkerRuntime(workerId, adapter, processor, properties, clock);
    }

    private OutboxEvent event(String aggregateId, String dedupeKey) {
        ObjectNode payload = jsonMapper.createObjectNode();
        payload.put("conversionId", aggregateId);
        payload.put("workspaceId", workspace.getId().toString());
        payload.put("amount", 42.5);
        return new OutboxEvent("tracking.conversion.created", workspace.getId(),
                "CONVERSION", aggregateId, payload, dedupeKey);
    }

    @Test
    void appendRequiresMandatoryTransactionDeduplicatesAndRollsBack() {
        assertThrows(IllegalTransactionStateException.class,
                () -> outboxEventService.append(event("agg-mandatory", null)));

        UUID first = tx.execute(status -> outboxEventService.append(event("agg-1", "agg-1:created")));
        UUID second = tx.execute(status -> outboxEventService.append(event("agg-1", "agg-1:created")));
        assertNotNull(first);
        assertEquals(first, second);
        assertEquals(1, count("SELECT COUNT(*) FROM outbox_events WHERE dedupe_key = ?", "agg-1:created"));
        assertEquals("agg-1", jdbcTemplate.queryForObject(
                "SELECT payload->>'conversionId' FROM outbox_events WHERE id = ?", String.class, first));

        UUID otherType = tx.execute(status -> outboxEventService.append(new OutboxEvent(
                "tracking.conversion.status_changed", workspace.getId(), "CONVERSION", "agg-1",
                jsonMapper.createObjectNode().put("toStatus", "APPROVED"), "agg-1:created")));
        assertNotNull(otherType);
        assertNotEquals(first, otherType);

        assertThrows(IllegalStateException.class, () -> tx.execute(status -> {
            outboxEventService.append(event("agg-rollback", "agg-rollback:created"));
            throw new IllegalStateException("force rollback");
        }));
        assertEquals(0, count("SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ?", "agg-rollback"));

        assertThrows(IllegalArgumentException.class, () -> tx.execute(status -> outboxEventService.append(
                new OutboxEvent("offer.created", workspace.getId(), "OFFER", "x", jsonMapper.createObjectNode(), null))));
        assertThrows(IllegalArgumentException.class, () -> tx.execute(status -> outboxEventService.append(
                new OutboxEvent("Bad.Type.Name", workspace.getId(), "X", "x", jsonMapper.createObjectNode(), null))));
        assertThrows(IllegalArgumentException.class, () -> tx.execute(status -> outboxEventService.append(
                new OutboxEvent("tracking.conversion.created", workspace.getId(), "X", "x",
                        jsonMapper.createArrayNode(), null))));
        ObjectNode tooBig = jsonMapper.createObjectNode();
        tooBig.put("blob", "x".repeat(17 * 1024));
        assertThrows(IllegalArgumentException.class, () -> tx.execute(status -> outboxEventService.append(
                new OutboxEvent("tracking.conversion.created", workspace.getId(), "X", "x", tooBig, null))));
        assertThrows(IllegalArgumentException.class, () -> tx.execute(status -> outboxEventService.append(
                new OutboxEvent("tracking.conversion.created", null, "X", "x", jsonMapper.createObjectNode(), null))));
    }

    @Test
    void dispatcherDeliversEventOnceAndMarksDone() {
        UUID eventId = append("agg-deliver", "agg-deliver:created");
        WorkerRuntime runtime = runtime("outbox-w1");

        WorkerRuntime.TickResult first = runtime.tick();
        assertEquals(1, first.claimed());
        assertEquals(1, first.succeeded());
        OutboxEventRecord record = repository.findById(eventId).orElseThrow();
        assertEquals(OutboxEventStatus.DONE, record.getStatus());
        assertEquals(1, record.getAttempts());
        assertNotNull(record.getProcessedAt());
        assertNull(record.getLastErrorCode());
        assertEquals(1, RecordingSubscriber.RECEIVED.size());
        EventEnvelope envelope = RecordingSubscriber.RECEIVED.get(0);
        assertEquals(eventId, envelope.eventId());
        assertEquals("tracking.conversion.created", envelope.eventType());
        assertEquals(workspace.getId(), envelope.workspaceId());
        assertEquals("agg-deliver", envelope.payload().get("conversionId").asString());
        assertNotNull(envelope.occurredAt());

        WorkerRuntime.TickResult second = runtime.tick();
        assertEquals(0, second.claimed());
        assertEquals(1, RecordingSubscriber.RECEIVED.size());
    }

    @Test
    void subscriberFailureRetriesWithBackoffThenSucceeds() {
        FailingSubscriber.FAILURES_REMAINING.set(1);
        UUID eventId = append("agg-retry", "agg-retry:created");
        WorkerRuntime runtime = runtime("outbox-w2");

        Instant tickTime = clock.instant();
        WorkerRuntime.TickResult first = runtime.tick();
        assertEquals(1, first.claimed());
        assertEquals(1, first.retried());
        OutboxEventRecord record = repository.findById(eventId).orElseThrow();
        assertEquals(OutboxEventStatus.FAILED, record.getStatus());
        assertEquals(1, record.getAttempts());
        assertEquals("TRANSIENT_FAILURE", record.getLastErrorCode());
        assertEquals(tickTime.plusSeconds(5), record.getAvailableAt());
        assertEquals(0, RecordingSubscriber.RECEIVED.size());

        assertEquals(0, runtime.tick().claimed());
        clock.advance(Duration.ofSeconds(6));
        WorkerRuntime.TickResult second = runtime.tick();
        assertEquals(1, second.claimed());
        assertEquals(1, second.succeeded());
        record = repository.findById(eventId).orElseThrow();
        assertEquals(OutboxEventStatus.DONE, record.getStatus());
        assertEquals(2, record.getAttempts());
        assertEquals(1, RecordingSubscriber.RECEIVED.size());
    }

    @Test
    void exhaustedRetriesMoveEventToDead() {
        FailingSubscriber.FAILURES_REMAINING.set(1_000);
        UUID eventId = append("agg-dead", "agg-dead:created");
        WorkerRuntime runtime = runtime("outbox-w3");
        for (int attempt = 1; attempt <= 8; attempt++) {
            WorkerRuntime.TickResult tick = runtime.tick();
            assertEquals(1, tick.claimed(), "attempt " + attempt);
            if (attempt < 8) {
                assertEquals(1, tick.retried(), "attempt " + attempt);
                clock.advance(Duration.ofHours(1));
            } else {
                assertEquals(1, tick.dead(), "attempt " + attempt);
            }
        }
        OutboxEventRecord record = repository.findById(eventId).orElseThrow();
        assertEquals(OutboxEventStatus.DEAD, record.getStatus());
        assertEquals(8, record.getAttempts());
        assertEquals("TRANSIENT_FAILURE", record.getLastErrorCode());
        clock.advance(Duration.ofHours(1));
        assertEquals(0, runtime.tick().claimed());
        assertEquals(1L, runtime.metrics().get("outbox.dead"));
    }

    @Test
    void leaseExpiryRecoveryRedeliversEvent() {
        UUID eventId = append("agg-lease", "agg-lease:created");
        List<com.affiliateos.backend.automation.application.runtime.WorkItem> claimed =
                adapter.claimBatch("crashed-worker", 1, Duration.ofMillis(1), clock.instant());
        assertEquals(1, claimed.size());
        assertEquals(eventId, claimed.get(0).id());
        OutboxEventRecord record = repository.findById(eventId).orElseThrow();
        assertEquals(OutboxEventStatus.PROCESSING, record.getStatus());
        assertEquals(1, record.getAttempts());

        clock.advance(Duration.ofSeconds(2));
        WorkerRuntime runtime = runtime("outbox-w4");
        WorkerRuntime.TickResult recovery = runtime.tick();
        assertEquals(1, recovery.recovered());
        record = repository.findById(eventId).orElseThrow();
        assertEquals(OutboxEventStatus.FAILED, record.getStatus());
        assertEquals(1, record.getAttempts());
        assertEquals("TRANSIENT_FAILURE", record.getLastErrorCode());

        clock.advance(Duration.ofSeconds(6));
        WorkerRuntime.TickResult delivery = runtime.tick();
        assertEquals(1, delivery.claimed());
        assertEquals(1, delivery.succeeded());
        record = repository.findById(eventId).orElseThrow();
        assertEquals(OutboxEventStatus.DONE, record.getStatus());
        assertEquals(2, record.getAttempts());
        assertEquals(1, RecordingSubscriber.RECEIVED.size());
    }

    @Test
    void concurrentWorkersDeliverAnEventOnlyOnce() throws Exception {
        UUID eventId = append("agg-concurrent", "agg-concurrent:created");
        WorkerRuntime first = runtime("outbox-c1");
        WorkerRuntime second = runtime("outbox-c2");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<WorkerRuntime.TickResult> a = executor.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                return first.tick();
            });
            Future<WorkerRuntime.TickResult> b = executor.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                return second.tick();
            });
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            int totalClaimed = a.get(30, TimeUnit.SECONDS).claimed() + b.get(30, TimeUnit.SECONDS).claimed();
            assertEquals(1, totalClaimed);
        } finally {
            executor.shutdownNow();
        }
        OutboxEventRecord record = repository.findById(eventId).orElseThrow();
        assertEquals(OutboxEventStatus.DONE, record.getStatus());
        assertEquals(1, record.getAttempts());
        assertEquals(1, RecordingSubscriber.RECEIVED.size());
    }

    private UUID append(String aggregateId, String dedupeKey) {
        UUID id = tx.execute(status -> outboxEventService.append(event(aggregateId, dedupeKey)));
        assertNotNull(id);
        return id;
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }
}
