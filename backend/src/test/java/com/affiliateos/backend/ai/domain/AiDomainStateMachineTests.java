package com.affiliateos.backend.ai.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiDomainStateMachineTests {

    private static final Instant T0 = Instant.parse("2026-12-30T00:00:00Z");
    private static final String SHA = "0123456789abcdef".repeat(4);
    private static final UUID WS = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();
    private static final UUID RUN = UUID.randomUUID();

    // ------------------------------------------------------------ task

    private static AgentTask newTask(String idempotencyKey) {
        return AgentTask.create(
                WS, UUID.randomUUID(), UUID.randomUUID(), "Task",
                Map.of("k", "v"), Map.of(), SHA, USER,
                AgentTask.TriggerSource.MANUAL, idempotencyKey, 600, 1000L,
                new BigDecimal("0.5"), 0, T0);
    }

    @Test
    void taskRunsThroughApprovalAndSucceeds() {
        AgentTask task = newTask("idem-1");
        assertEquals(AgentTask.Status.QUEUED, task.getStatus());

        task.markRunning(T0);
        assertEquals(AgentTask.Status.RUNNING, task.getStatus());
        task.waitForApproval(T0);
        assertEquals(AgentTask.Status.WAITING_APPROVAL, task.getStatus());
        task.resumeFromApproval(T0);
        assertEquals(AgentTask.Status.RUNNING, task.getStatus());
        task.succeed(RUN, T0);
        assertEquals(AgentTask.Status.SUCCEEDED, task.getStatus());
        assertEquals(RUN, task.getFinalRunId());
        assertTrue(task.isTerminal());

        assertThrows(IllegalStateException.class, () -> task.pause(T0));
        assertThrows(IllegalStateException.class, () -> task.cancel(USER, T0));
        assertThrows(IllegalStateException.class, () -> task.retry(T0));
    }

    @Test
    void taskPauseResumeAndIdempotentCancel() {
        AgentTask task = newTask("idem-2");
        task.markRunning(T0);
        task.pause(T0);
        assertEquals(AgentTask.Status.PAUSED, task.getStatus());
        assertThrows(IllegalStateException.class, () -> task.pause(T0));
        task.resume(T0);
        assertEquals(AgentTask.Status.QUEUED, task.getStatus());
        task.cancel(USER, T0);
        assertEquals(AgentTask.Status.CANCELLED, task.getStatus());
        assertEquals(USER, task.getCancelledBy());
        task.cancel(OTHER, T0);
        assertEquals(AgentTask.Status.CANCELLED, task.getStatus());
        assertEquals(USER, task.getCancelledBy());
    }

    @Test
    void taskFailureCanBeRetriedAndTimeoutIsTerminalUntilRetry() {
        AgentTask failed = newTask("idem-3");
        failed.markRunning(T0);
        failed.fail(RUN, "MODEL_TIMEOUT", T0);
        assertEquals(AgentTask.Status.FAILED, failed.getStatus());
        assertEquals("MODEL_TIMEOUT", failed.getFailureCode());
        failed.retry(T0);
        assertEquals(AgentTask.Status.QUEUED, failed.getStatus());

        AgentTask timedOut = newTask("idem-4");
        timedOut.markRunning(T0);
        timedOut.timeOut(RUN, T0);
        assertEquals(AgentTask.Status.TIMED_OUT, timedOut.getStatus());
        assertEquals("TIMEOUT", timedOut.getFailureCode());
    }

    @Test
    void outboxClaimBoundariesAreInclusive() {
        AgentTaskOutbox outbox = AgentTaskOutbox.create(
                WS, UUID.randomUUID(), null, AgentTaskOutbox.EventType.DISPATCH_RUN, Map.of(), SHA, T0);
        assertThrows(IllegalStateException.class,
                () -> outbox.claim("worker-1", T0.minusMillis(1), Duration.ofSeconds(30)));
        outbox.claim("worker-1", T0, Duration.ofSeconds(30)); // available_at == now is claimable
        assertEquals("worker-1", outbox.getClaimedBy());
        Instant leaseExpiry = outbox.getLeaseExpiresAt();
        assertThrows(IllegalStateException.class,
                () -> outbox.claim("worker-2", leaseExpiry.minusMillis(1), Duration.ofSeconds(30)));
        outbox.claim("worker-2", leaseExpiry, Duration.ofSeconds(30)); // lease_expires_at == now is reclaimable
        assertEquals("worker-2", outbox.getClaimedBy());
        assertEquals(2, outbox.getAttempts());
    }

    @Test
    void taskAttachRunRequeueAndOutboxMarkDead() {
        AgentTask task = newTask("idem-dispatch");
        task.markRunning(T0);
        UUID runId = UUID.randomUUID();
        task.attachRun(runId, T0);
        assertEquals(runId, task.getFinalRunId());
        task.requeue(T0);
        assertEquals(AgentTask.Status.QUEUED, task.getStatus());
        assertThrows(IllegalStateException.class, () -> task.requeue(T0));

        AgentTaskOutbox outbox = AgentTaskOutbox.create(
                WS, UUID.randomUUID(), null, AgentTaskOutbox.EventType.DISPATCH_RUN, Map.of(), SHA, T0);
        outbox.claim("worker-1", T0, Duration.ofSeconds(30));
        outbox.markDead("AGENT_RETRY_EXHAUSTED", T0);
        assertEquals(AgentTaskOutbox.Status.DEAD, outbox.getStatus());
        assertThrows(IllegalStateException.class, () -> outbox.markDelivered(T0));
        assertThrows(IllegalStateException.class, () -> outbox.markDead("x", T0));
    }

    @Test
    void taskRejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class, () -> AgentTask.create(
                WS, UUID.randomUUID(), UUID.randomUUID(), null, Map.of(), Map.of(),
                "not-a-hash", USER, AgentTask.TriggerSource.MANUAL, null, 600, null, null, 0, T0));
        assertThrows(IllegalArgumentException.class, () -> AgentTask.create(
                WS, UUID.randomUUID(), UUID.randomUUID(), null, Map.of(), Map.of(),
                SHA, USER, AgentTask.TriggerSource.MANUAL, null, 10, null, null, 0, T0));
        assertThrows(IllegalArgumentException.class, () -> AgentTask.create(
                WS, UUID.randomUUID(), UUID.randomUUID(), null, Map.of(), Map.of(),
                SHA, USER, AgentTask.TriggerSource.MANUAL, null, 600, 0L, null, 0, T0));
        assertThrows(IllegalArgumentException.class, () -> AgentTask.create(
                WS, UUID.randomUUID(), UUID.randomUUID(), null, Map.of(), Map.of(),
                SHA, USER, AgentTask.TriggerSource.MANUAL, null, 600, null, null, 20, T0));
    }

    // ------------------------------------------------------------ versions

    @Test
    void agentVersionPublishThenArchiveOnlyOnce() {
        AgentVersion version = AgentVersion.createDraft(
                WS, UUID.randomUUID(), 1, UUID.randomUUID(), "gpt-test",
                Map.of("temperature", 0), null, Map.of("type", "object"),
                600, 1000L, new BigDecimal("0.5"), USER, T0);
        assertEquals(AgentVersion.Status.DRAFT, version.getStatus());
        version.publish(USER, T0);
        assertEquals(AgentVersion.Status.PUBLISHED, version.getStatus());
        assertThrows(IllegalStateException.class, () -> version.publish(USER, T0));
        version.archive(T0);
        assertEquals(AgentVersion.Status.ARCHIVED, version.getStatus());
        assertThrows(IllegalStateException.class, () -> version.archive(T0));
        assertThrows(IllegalStateException.class, () -> version.publish(USER, T0));
    }

    @Test
    void promptVersionValidatesPlaceholdersAndPublishes() {
        List<Map<String, Object>> variables = List.of(Map.of("name", "brief", "required", true, "type", "string"));
        PromptVersion prompt = PromptVersion.createDraft(
                WS, "content_writer", 1, "Writer", "Write about {{brief}}", variables, USER, T0);
        assertNotNull(prompt.getContentHash());
        assertEquals(64, prompt.getContentHash().length());
        prompt.publish(USER, T0);
        assertEquals(PromptVersion.Status.PUBLISHED, prompt.getStatus());
        assertThrows(IllegalStateException.class, () -> prompt.publish(USER, T0));

        assertThrows(IllegalArgumentException.class, () -> PromptVersion.createDraft(
                WS, "content_writer", 2, null, "Write about {{missing}}", variables, USER, T0));
        assertThrows(IllegalArgumentException.class, () -> PromptVersion.createDraft(
                WS, "content_writer", 2, null, "broken {{brief", variables, USER, T0));
        assertThrows(IllegalArgumentException.class, () -> PromptVersion.createDraft(
                WS, "content_writer", 2, null, "{{brief}}", List.of(), USER, T0));
    }

    @Test
    void agentCanBeUpdatedThenArchived() {
        Agent agent = Agent.create(WS, "content_writer", "Content Writer", "desc", USER, T0);
        agent.update("Content Writer v2", "updated", T0);
        assertEquals("Content Writer v2", agent.getName());
        agent.archive(T0);
        assertEquals(Agent.Status.ARCHIVED, agent.getStatus());
        assertThrows(IllegalStateException.class, () -> agent.update("x", null, T0));
        assertThrows(IllegalStateException.class, () -> agent.archive(T0));
    }

    // ------------------------------------------------------------ approval

    private static final UUID DECISION = UUID.randomUUID();

    private static AgentApproval approval(Instant expiresAt, UUID requestedBy) {
        return AgentApproval.create(new ApprovalDraft(
                WS, DECISION, null, "campaign.budget.update", "campaign.update_budget",
                OperationClass.FINANCIAL_ACTION, USER, requestedBy, "CAMPAIGN", UUID.randomUUID(),
                null, Map.of("status", "ACTIVE"),
                Map.of("actionType", "campaign.budget.update"),
                SHA, "v1", new BigDecimal("100.000000"), "CNY", "MONTHLY",
                "v1", RiskLevel.HIGH, expiresAt, Map.of("preview", "redacted"), null), T0);
    }

    @Test
    void approvalIsDecidedOnceAndConsumedOnce() {
        AgentApproval approval = approval(T0.plus(Duration.ofHours(24)), USER);
        assertEquals(AgentApproval.Status.PENDING, approval.getStatus());

        approval.approve(OTHER, "ok", T0);
        assertEquals(AgentApproval.Status.APPROVED, approval.getStatus());
        assertEquals(OTHER, approval.getApproverUserId());
        assertThrows(IllegalStateException.class, () -> approval.reject(OTHER, "late", T0));

        approval.consume("exec-ref-1", T0);
        assertEquals(AgentApproval.Status.CONSUMED, approval.getStatus());
        assertNotNull(approval.getConsumedAt());
        assertThrows(IllegalStateException.class, () -> approval.consume("exec-ref-2", T0));
        assertThrows(IllegalStateException.class, () -> approval.cancel(T0));
    }

    @Test
    void approvalRejectsSelfApprovalAndExpiredDecisions() {
        AgentApproval approval = approval(T0.plus(Duration.ofHours(24)), USER);
        assertThrows(IllegalArgumentException.class, () -> approval.approve(USER, "self", T0));
        assertEquals(AgentApproval.Status.PENDING, approval.getStatus());

        AgentApproval requesterIsDifferent = approval(T0.plus(Duration.ofHours(24)), OTHER);
        assertThrows(IllegalArgumentException.class, () -> requesterIsDifferent.approve(OTHER, "requester", T0));

        Instant afterExpiry = T0.plus(Duration.ofHours(25));
        assertThrows(IllegalStateException.class, () -> approval.approve(OTHER, "late", afterExpiry));
        approval.markExpired(afterExpiry);
        assertEquals(AgentApproval.Status.EXPIRED, approval.getStatus());
        assertThrows(IllegalStateException.class, () -> approval.approve(OTHER, "late", afterExpiry));
        assertThrows(IllegalStateException.class, () -> approval.consume("exec-ref", afterExpiry));
    }

    @Test
    void approvalRejectAndCancelAreTerminal() {
        AgentApproval rejected = approval(T0.plus(Duration.ofHours(24)), USER);
        rejected.reject(OTHER, "no", T0);
        assertEquals(AgentApproval.Status.REJECTED, rejected.getStatus());
        assertThrows(IllegalStateException.class, () -> rejected.approve(OTHER, "late", T0));
        assertThrows(IllegalStateException.class, () -> rejected.cancel(T0));

        AgentApproval cancelled = approval(T0.plus(Duration.ofHours(24)), USER);
        cancelled.cancel(T0);
        assertEquals(AgentApproval.Status.CANCELLED, cancelled.getStatus());
        assertThrows(IllegalStateException.class, () -> cancelled.consume("exec-ref", T0));

        assertThrows(IllegalArgumentException.class, () -> approval(T0.minusSeconds(1), USER));
    }

    // ------------------------------------------------------------ outbox

    @Test
    void outboxClaimsAndDiesAfterMaxAttempts() {
        AgentTaskOutbox outbox = AgentTaskOutbox.create(
                WS, UUID.randomUUID(), null, AgentTaskOutbox.EventType.DISPATCH_RUN,
                Map.of(), SHA, T0);
        Instant now = T0;
        for (int attempt = 1; attempt <= AgentTaskOutbox.DEFAULT_MAX_ATTEMPTS; attempt++) {
            now = now.plusSeconds(10);
            outbox.claim("worker-1", now, Duration.ofSeconds(30));
            assertEquals(attempt, outbox.getAttempts());
            outbox.markFailed("boom", Duration.ofSeconds(5), now);
        }
        assertEquals(AgentTaskOutbox.Status.DEAD, outbox.getStatus());
        assertTrue(outbox.isDead());
        final Instant afterExhaustion = now.plusSeconds(60);
        assertThrows(IllegalStateException.class, () -> outbox.claim("worker-1", afterExhaustion, Duration.ofSeconds(30)));
    }

    @Test
    void outboxRespectsBackoffAndLeaseExpiry() {
        AgentTaskOutbox outbox = AgentTaskOutbox.create(
                WS, UUID.randomUUID(), null, AgentTaskOutbox.EventType.DISPATCH_RUN,
                Map.of(), SHA, T0);
        outbox.claim("worker-1", T0, Duration.ofSeconds(30));
        outbox.markFailed("boom", Duration.ofSeconds(30), T0);
        assertEquals(AgentTaskOutbox.Status.PENDING, outbox.getStatus());
        assertEquals(T0.plusSeconds(30), outbox.getAvailableAt());
        assertThrows(IllegalStateException.class, () -> outbox.claim("worker-1", T0.plusSeconds(10), Duration.ofSeconds(30)));

        outbox.claim("worker-1", T0.plusSeconds(30), Duration.ofSeconds(30));
        assertEquals(AgentTaskOutbox.Status.CLAIMED, outbox.getStatus());
        // Lease expired: another worker may reclaim it.
        outbox.claim("worker-2", T0.plusSeconds(61), Duration.ofSeconds(30));
        assertEquals(3, outbox.getAttempts());
        assertEquals("worker-2", outbox.getClaimedBy());
        outbox.markDelivered(T0.plusSeconds(62));
        assertEquals(AgentTaskOutbox.Status.DELIVERED, outbox.getStatus());
    }

    // ------------------------------------------------------------ run / usage

    @Test
    void runAggregatesUsageAndBecomesTerminalOnce() {
        AgentRun run = AgentRun.start(
                WS, UUID.randomUUID(), 1, UUID.randomUUID(), UUID.randomUUID(),
                "gpt-test", "USD", T0);
        assertEquals(AgentRun.Status.RUNNING, run.getStatus());
        run.recordUsage(100, 50, new BigDecimal("0.012"), "USD", 2, 1, 0, T0);
        assertEquals(150, run.getTokensTotal());
        assertEquals(2, run.getToolCallCount());
        run.succeed(Map.of("ok", true), T0);
        assertEquals(AgentRun.Status.SUCCEEDED, run.getStatus());
        assertThrows(IllegalStateException.class, () -> run.fail("X", "y", T0));
        assertThrows(IllegalStateException.class, () -> run.heartbeat(T0));
        assertThrows(IllegalArgumentException.class, () -> AgentRun.start(
                WS, UUID.randomUUID(), 1, UUID.randomUUID(), UUID.randomUUID(), "gpt-test", "usd", T0));
        assertThrows(IllegalArgumentException.class, () -> AgentRun.start(
                WS, UUID.randomUUID(), 0, UUID.randomUUID(), UUID.randomUUID(), "gpt-test", "USD", T0));
    }

    @Test
    void runFailureTimeoutAndCancelPaths() {
        AgentRun failed = AgentRun.start(WS, UUID.randomUUID(), 1, UUID.randomUUID(), UUID.randomUUID(), "m", "USD", T0);
        failed.fail("MODEL_TIMEOUT", "provider timed out", T0);
        assertEquals(AgentRun.Status.FAILED, failed.getStatus());
        assertThrows(IllegalStateException.class, () -> failed.cancel(T0));

        AgentRun timedOut = AgentRun.start(WS, UUID.randomUUID(), 1, UUID.randomUUID(), UUID.randomUUID(), "m", "USD", T0);
        timedOut.timeOut(T0);
        assertEquals(AgentRun.Status.TIMED_OUT, timedOut.getStatus());
        assertEquals("TIMEOUT", timedOut.getErrorCode());

        AgentRun cancelled = AgentRun.start(WS, UUID.randomUUID(), 1, UUID.randomUUID(), UUID.randomUUID(), "m", "USD", T0);
        cancelled.cancel(T0);
        assertEquals(AgentRun.Status.CANCELLED, cancelled.getStatus());
    }

    // ------------------------------------------------------------ decision

    private static AiDecision decision(AiDecision.ApprovalRequirement requirement) {
        return AiDecision.create(new AiDecisionDraft(
                WS, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                AiDecision.Origin.AI, "Raise budget for campaign", Map.of("digest", SHA), "analysis",
                Map.of("actionType", "campaign.budget.update"), Map.of("metrics", List.of()),
                RiskLevel.HIGH, OperationClass.FINANCIAL_ACTION, new BigDecimal("0.800"), requirement,
                SHA, "v1", USER, SHA, T0.plus(Duration.ofDays(7)), "CAMPAIGN", UUID.randomUUID(), USER), T0);
    }

    @Test
    void decisionRunsApprovalExecutionVerificationEvaluation() {
        AiDecision decision = decision(AiDecision.ApprovalRequirement.REQUIRED);
        assertEquals(AiDecision.Status.PROPOSED, decision.getStatus());
        assertEquals(AiDecision.ApprovalStatus.PENDING, decision.getApprovalStatus());

        UUID approvalId = UUID.randomUUID();
        decision.requireApproval(approvalId, T0);
        assertEquals(AiDecision.Status.PENDING_APPROVAL, decision.getStatus());
        assertEquals(approvalId, decision.getApprovalId());

        decision.approve(T0);
        assertEquals(AiDecision.Status.APPROVED, decision.getStatus());
        assertEquals(AiDecision.ApprovalStatus.APPROVED, decision.getApprovalStatus());

        decision.startExecution(T0);
        assertEquals(AiDecision.Status.EXECUTING, decision.getStatus());
        assertEquals(AiDecision.ExecutionStatus.EXECUTING, decision.getExecutionStatus());

        decision.markExecuted("exec-ref-1", Map.of("outcome", "OK"), T0);
        assertEquals(AiDecision.Status.EXECUTED, decision.getStatus());
        assertEquals(AiDecision.ExecutionStatus.SUCCEEDED, decision.getExecutionStatus());

        decision.markVerified(T0);
        assertEquals(AiDecision.Status.VERIFIED, decision.getStatus());
        assertEquals(AiDecision.VerificationResult.VERIFIED, decision.getVerificationResult());

        decision.markEvaluated(
                Map.of("verdict", "IMPROVED"),
                Map.of("asOf", "2027-01-06", "formulaVersion", "v1"),
                T0.plus(Duration.ofDays(7)));
        assertEquals(AiDecision.Status.EVALUATED, decision.getStatus());
        assertThrows(IllegalStateException.class, () -> decision.cancel(T0));
    }

    @Test
    void decisionWithoutApprovalCannotRequestApprovalOrBeApprovedTwice() {
        AiDecision decision = decision(AiDecision.ApprovalRequirement.NONE);
        assertEquals(AiDecision.ApprovalStatus.NOT_REQUIRED, decision.getApprovalStatus());
        assertThrows(IllegalStateException.class, () -> decision.requireApproval(UUID.randomUUID(), T0));
        decision.approve(T0);
        assertEquals(AiDecision.Status.APPROVED, decision.getStatus());
        assertThrows(IllegalStateException.class, () -> decision.approve(T0));

        AiDecision rejected = decision(AiDecision.ApprovalRequirement.REQUIRED);
        rejected.reject(T0);
        assertEquals(AiDecision.Status.REJECTED, rejected.getStatus());
        assertThrows(IllegalStateException.class, () -> rejected.startExecution(T0));
    }

    @Test
    void decisionRetryAfterFailedExecutionAndSupersedeOnlyBeforeExecution() {
        AiDecision decision = decision(AiDecision.ApprovalRequirement.NONE);
        decision.approve(T0);
        decision.startExecution(T0);
        decision.markExecutionFailed(Map.of("errorCode", "TIMEOUT"), T0);
        assertEquals(AiDecision.Status.EXECUTION_FAILED, decision.getStatus());
        assertEquals(AiDecision.ExecutionStatus.FAILED, decision.getExecutionStatus());

        decision.retryExecution(T0);
        assertEquals(AiDecision.Status.EXECUTING, decision.getStatus());
        decision.markExecuted("exec-ref-2", Map.of("outcome", "OK"), T0);
        assertThrows(IllegalStateException.class, () -> decision.supersede(UUID.randomUUID(), T0));
        assertThrows(IllegalStateException.class, () -> decision.retryExecution(T0));

        AiDecision superseded = decision(AiDecision.ApprovalRequirement.REQUIRED);
        superseded.requireApproval(UUID.randomUUID(), T0);
        superseded.approve(T0);
        UUID newer = UUID.randomUUID();
        superseded.supersede(newer, T0);
        assertEquals(AiDecision.Status.SUPERSEDED, superseded.getStatus());
        assertEquals(newer, superseded.getSupersededByDecisionId());
    }

    @Test
    void decisionRejectsAiOriginWithoutProvenanceAndInvalidConfidence() {
        assertThrows(IllegalArgumentException.class, () -> AiDecision.create(new AiDecisionDraft(
                WS, null, null, null, null, AiDecision.Origin.AI, "objective",
                Map.of(), null, Map.of("actionType", "campaign.budget.update"), null,
                RiskLevel.HIGH, OperationClass.FINANCIAL_ACTION, null,
                AiDecision.ApprovalRequirement.REQUIRED, SHA, "v1", USER, SHA, null, "CAMPAIGN", null, USER), T0));
        assertThrows(IllegalArgumentException.class, () -> AiDecision.create(new AiDecisionDraft(
                WS, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                AiDecision.Origin.AI, "objective", Map.of(), null,
                Map.of("actionType", "campaign.budget.update"), null,
                RiskLevel.HIGH, OperationClass.FINANCIAL_ACTION, new BigDecimal("1.5"),
                AiDecision.ApprovalRequirement.REQUIRED, SHA, "v1", USER, SHA, null, "CAMPAIGN", null, USER), T0));
    }

    @Test
    void decisionRecordAcceptanceAndRejectionAreRecordOnlyTransitions() {
        AiDecision required = AiDecision.create(new AiDecisionDraft(
                WS, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                AiDecision.Origin.AI, "objective", Map.of(), null,
                Map.of("action_type", "campaign.budget.update"), null,
                RiskLevel.CRITICAL, OperationClass.FINANCIAL_ACTION, new BigDecimal("0.9"),
                AiDecision.ApprovalRequirement.REQUIRED, SHA, "v1", USER, SHA, null, "CAMPAIGN", null, USER), T0);
        assertEquals(AiDecision.Status.PROPOSED, required.getStatus());
        assertEquals(AiDecision.ApprovalStatus.PENDING, required.getApprovalStatus());
        assertEquals(AiDecision.ExecutionStatus.NOT_STARTED, required.getExecutionStatus());

        required.recordAcceptance(T0);
        assertEquals(AiDecision.Status.APPROVED, required.getStatus());
        assertEquals(AiDecision.ApprovalStatus.PENDING, required.getApprovalStatus(),
                "record-level acceptance is NOT an approval record: approvalStatus is untouched");
        assertEquals(AiDecision.ExecutionStatus.NOT_STARTED, required.getExecutionStatus(), "nothing is executed");
        assertTrue(!required.isExecutionAuthorized(), "status=APPROVED from a record-level accept never authorizes execution");
        assertTrue(required.isRecordOnlyAcceptance());
        assertThrows(IllegalStateException.class, () -> required.recordAcceptance(T0));
        assertThrows(IllegalStateException.class, () -> required.recordRejection(T0));

        AiDecision rejected = AiDecision.create(new AiDecisionDraft(
                WS, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                AiDecision.Origin.AI, "objective", Map.of(), null,
                Map.of("action_type", "campaign.budget.update"), null,
                RiskLevel.CRITICAL, OperationClass.FINANCIAL_ACTION, null,
                AiDecision.ApprovalRequirement.REQUIRED, SHA, "v1", USER, SHA, null, "CAMPAIGN", null, USER), T0);
        rejected.recordRejection(T0);
        assertEquals(AiDecision.Status.REJECTED, rejected.getStatus());
        assertEquals(AiDecision.ApprovalStatus.PENDING, rejected.getApprovalStatus(),
                "record-level rejection is NOT an approval decision: approvalStatus is untouched");
        assertTrue(!rejected.isExecutionAuthorized());
        assertTrue(rejected.isRecordOnlyAcceptance());
        assertThrows(IllegalStateException.class, () -> rejected.recordRejection(T0));
        assertThrows(IllegalStateException.class, () -> rejected.recordAcceptance(T0));

        AiDecision prepare = AiDecision.create(new AiDecisionDraft(
                WS, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                AiDecision.Origin.AI, "objective", Map.of(), null,
                Map.of("action_type", "content.create_draft_version"), null,
                RiskLevel.LOW, OperationClass.PREPARE, null,
                AiDecision.ApprovalRequirement.NONE, SHA, "v1", USER, SHA, null, null, null, USER), T0);
        prepare.recordAcceptance(T0);
        assertEquals(AiDecision.Status.APPROVED, prepare.getStatus());
        assertEquals(AiDecision.ApprovalStatus.NOT_REQUIRED, prepare.getApprovalStatus());
        assertTrue(!prepare.isExecutionAuthorized(), "no approval record => never execution-authorized");
        assertTrue(prepare.isRecordOnlyAcceptance());
    }

    // ------------------------------------------------------------ pricing

    @Test
    void modelPricingValidatesAmountsAndCurrency() {
        ModelPricing pricing = ModelPricing.create(
                "openai", "gpt-test", new BigDecimal("0.001500"), new BigDecimal("0.003000"),
                "USD", java.time.LocalDate.of(2027, 1, 1), "v1", T0);
        assertEquals("USD", pricing.getCurrency());
        assertThrows(IllegalArgumentException.class, () -> ModelPricing.create(
                "openai", "gpt-test", new BigDecimal("-1"), BigDecimal.ONE, "USD",
                java.time.LocalDate.of(2027, 1, 1), "v1", T0));
        assertThrows(IllegalArgumentException.class, () -> ModelPricing.create(
                "openai", "gpt-test", BigDecimal.ONE, BigDecimal.ONE, "usd",
                java.time.LocalDate.of(2027, 1, 1), "v1", T0));
    }
}
