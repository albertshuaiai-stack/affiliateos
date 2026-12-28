# Phase 3.8.9 — Production Application Workflow Acceptance Plan

- Phase: 3.8.9.1
- Status: PLANNING
- Environment: AffiliateOS production VPS
- Scope: Application authentication, authorization, email workflows, operational recovery
- Safety: Dedicated test identities and non-sensitive test data only

## 1. Purpose

Define a controlled acceptance plan for production application workflows.

This plan distinguishes:
- Existing automated test evidence.
- Production configuration and deployment evidence.
- Runtime acceptance that must still be executed.
- Tests that must remain isolated from production.

No workflow is considered production-accepted merely because a corresponding automated test exists.

## 2. Scope and exclusions

### In scope

1. JWT signing and verification key loading.
2. Login, authenticated identity lookup, and inactive-account token rejection.
3. Refresh-token rotation, replay detection, and logout.
4. Workspace isolation and RBAC enforcement.
5. Email verification and resend rate limiting.
6. Email outbox dispatch, provider failures, and retry behavior.
7. Application logs and service recovery.
8. Non-destructive backup and restore verification.

### Explicit exclusions

- No real user account mutation.
- No production user password or credential reset.
- No production database deletion, truncation, or schema modification.
- No replay or forced revocation of real users' refresh tokens.
- No intentional production outage or destructive fault injection.
- No bulk email delivery or unsolicited email.
- No production restore over the live database.
- No Flyway migration execution as part of this acceptance phase.
- No firewall, SSH, Nginx, TLS, or Docker topology changes in this phase.

## 3. Acceptance safety levels

| Level | Description | Production permission |
|---|---|---|
| P1 | Read-only inspection and configuration verification | Allowed |
| P2 | Controlled workflow using dedicated test identities and non-sensitive data | Allowed after preconditions and explicit approval |
| P3 | Failure injection, replay, concurrency stress, and provider failure simulation | Isolated environment by default |
| P4 | Restore to an independent target and verify recovered data | Allowed only with isolated destination |

Each execution record must identify its level. P3 must not be silently converted into a production test.

## 4. Preconditions and safety controls

Before P2 or P4:

- Confirm the production deployment and service health.
- Confirm the operator is connected to the intended VPS and deployment.
- Confirm the dedicated test identity is not associated with a real user.
- Use a dedicated mailbox or controlled test recipient.
- Use non-sensitive test data.
- Confirm the test does not require changing production secrets or account state outside the dedicated test identity.
- Capture the initial state needed to prove cleanup and isolation.
- Define a stop condition and recovery procedure before execution.

If a precondition is not met, mark the item BLOCKED. Do not improvise a production workaround.

## 5. JWT keys, login, and Access Token acceptance

### Existing implementation evidence

- Production configuration requires explicit JWT private-key and public-key paths.
- The production Compose configuration mounts the JWT directory read-only.
- Key configuration and decoder tests exist.
- Existing PostgreSQL integration coverage includes immediate rejection of previously issued Access Tokens after a user becomes inactive.

### Acceptance procedure

P1:
- Verify the deployed backend uses the production profile.
- Verify the configured key paths and read-only mount.
- Verify the expected key files exist and have restrictive host permissions.
- Verify the runtime process can read the keys without exposing private-key contents.
- Verify no development key path or fallback is active.

P2:
- Use a dedicated test identity.
- Perform login and verify the response is successful.
- Call the authenticated identity endpoint with the returned Access Token.
- Verify unauthenticated and invalid-token requests are rejected.
- Verify no token or secret is written to logs or acceptance evidence.

P2 inactive-account check:
- Only use a dedicated disposable test identity.
- Verify the account-state transition and Access Token rejection through an approved, controlled procedure.
- Do not change the state of an existing real user.

### Special gap

The current test-method inventory did not identify a dedicated `/auth/me` HTTP integration test. This is an acceptance item requiring direct runtime verification; the absence of a matching test method is not proof that the endpoint is missing.

## 6. Refresh Token rotation, replay, and logout

### Existing implementation evidence

PostgreSQL integration tests cover:
- Refresh rotation and session replacement.
- Replay revocation of the entire token family.
- Logout revocation of only the specified token family.
- Refresh/logout race handling.
- Concurrent refresh behavior and replay protection.
- Generic public refresh failure responses.

### Acceptance procedure

P1:
- Verify the deployed token configuration and session persistence dependencies.
- Verify application logs do not expose raw refresh tokens.

P2:
- Use a dedicated test identity and a dedicated login session.
- Verify a valid refresh request rotates the token.
- Verify the replaced token is no longer accepted.
- Verify logout invalidates only the test session.
- Verify another independent test session remains unaffected, if one is created for this test.

P3:
- Replay detection and concurrent refresh race tests must run in an isolated environment.
- Do not replay a real user's refresh token in production.
- Do not use production users to test family-wide revocation.

## 7. Workspace isolation and RBAC

### Existing implementation context

The application has workspace membership and role-based permissions. Existing roles include OWNER, ADMIN, and MEMBER.

### Acceptance procedure

P1:
- Verify the deployed application version and expected authorization configuration.
- Verify the production database schema compatibility assertion.

P2:
- Create or use dedicated test workspaces and test identities only through an approved workflow.
- Verify permitted actions for each test role.
- Verify unauthorized actions are rejected.
- Verify a user from one test workspace cannot access another test workspace's protected resources.
- Verify authorization failures do not disclose protected resource contents.

P3:
- Cross-workspace negative tests and concurrency tests should run in an isolated environment unless individually approved as safe for production.

No role changes to real users are permitted.

## 8. Email verification and resend rate limiting

### Existing implementation evidence

- Verification token PostgreSQL integration tests exist.
- Resend worker PostgreSQL integration tests exist.
- Redis-backed resend rate-limit integration tests exist.
- HTTP tests cover anonymous verification/resend behavior, validation failures, and rate-limit service unavailability.
- Verification service tests cover account-state protections.
- Registration integration tests cover atomic creation of the user, verification token, and encrypted outbox record.

### Production configuration boundary

- The production Config Tree is imported from the configured application secrets directory.
- Resend is disabled by default.
- The provider defaults to mock unless explicitly configured.
- The resend rate-limit HMAC key is supplied through Config Tree.
- Verification page URL is environment-configured.

### Acceptance procedure

P1:
- Verify the deployed provider type and resend-enabled setting.
- Verify required Config Tree secret files exist and have correct ownership and permissions without printing their contents.
- Verify Redis health and connectivity.
- Verify the configured verification URL is the intended HTTPS destination.

Production delivery gate:
- Do not enable Resend, change the provider type, enable the outbox scheduler, or modify provider credentials as part of this acceptance phase.
- If the deployed provider is mock or Resend is disabled, record real email delivery acceptance as BLOCKED.
- Any production configuration change needed to enable real delivery requires a separate change plan, impact assessment, and explicit approval.
- Do not manually trigger outbox dispatch unless the execution mechanism and its production impact have been reviewed and separately approved.

P2:
- Use a dedicated test account and controlled mailbox.
- Verify the registration/verification lifecycle.
- Verify resend returns the expected generic public response.
- Verify rate limiting is applied to the test identity.
- Verify no verification token or secret appears in logs.

P3:
- Redis outage, rate-limit HMAC misconfiguration, and high-volume resend tests belong in an isolated environment.
- Do not generate bulk email traffic against real recipients.

## 9. Email Outbox, Dispatcher, Provider, and retry

### Existing implementation evidence

PostgreSQL integration tests cover:
- Message claiming and batch limits.
- Availability time and lease expiry.
- Reclaiming expired leases.
- Concurrent workers and claim-token ownership.
- Delivery-attempt registration.
- Delivery state transitions.
- Prevention of stale workers completing reclaimed messages.

Dispatcher unit tests cover:
- Provider success.
- Transient provider failure and retry scheduling.
- Permanent provider failure.
- Maximum attempt handling.
- Provider exceptions.
- Invalid claims and malformed payloads.
- Continuing after an individual message failure.

Resend provider tests cover request construction and response validation.

### Production configuration boundary

- The scheduler is disabled by default.
- Scheduler creation is conditional on the explicit enabled property.
- The dispatcher is a separately configured component.
- Outbox payload encryption key and key version are supplied through Config Tree.
- Provider API credentials must not be exposed in command output or logs.

### Acceptance procedure

P1:
- Verify scheduler enabled/disabled state.
- Verify provider type and delivery configuration.
- Verify outbox encryption and key-version configuration without displaying secret values.
- Verify the dispatcher and scheduler runtime state through safe application evidence.

Production dispatch gate:
- Do not enable the outbox scheduler or change its interval as part of this acceptance phase.
- If the scheduler is disabled, record scheduled-dispatch runtime acceptance as BLOCKED; verify the disabled state without enabling it.
- Do not manually invoke the dispatcher in production without a separately reviewed execution procedure and explicit approval.
- A database record showing a pending or completed message is not, by itself, proof that the deployed scheduler and dispatcher workflow is accepted.

P2:
- Only after explicit approval, use a dedicated test recipient.
- Verify one controlled message is processed.
- Verify the resulting outbox state and delivery attempt evidence.
- Verify the message contains no sensitive production data.
- Verify logs do not expose encrypted payloads, plaintext tokens, or provider credentials.

P3:
- Provider timeout, transient failure, permanent failure, retry exhaustion, and worker lease races must be tested in isolation.
- Do not deliberately break the production provider or scheduler to simulate failure.

## 10. Logs, service recovery, and operational evidence

P1:
- Verify backend, PostgreSQL, and Redis health.
- Inspect relevant service logs for startup failures, repeated exceptions, and credential leakage.
- Verify log rotation and deployment audit records are operating.
- Verify the service restart/recovery procedure is documented and does not require destructive state changes.

P2:
- Any restart or recovery action affecting production requires a separate explicit approval and a pre-execution impact assessment.
- Verify recovery using health endpoints and application-level checks after an approved action.

Do not restart or recreate production services merely to satisfy this checklist.

## 11. Backup and restore verification

P1:
- Verify the documented backup process, backup destination, retention, encryption, and access controls.
- Verify the latest backup's existence, metadata, and integrity evidence without exposing secrets.

P4:
- Restore only to an independent, isolated destination.
- Never restore over the live production database.
- Verify database availability, expected schema version, and selected non-sensitive records.
- Record the restore destination and evidence.
- Remove temporary recovery resources only after confirming they are isolated and no longer required.

If an independent restore target is unavailable, mark this item BLOCKED.

## 12. Acceptance record

For every test, record:

- Acceptance item ID.
- Execution level (P1/P2/P3/P4).
- Date and operator.
- Target environment and deployed version.
- Preconditions.
- Test identity category (never record passwords or tokens).
- Actions performed.
- Expected result.
- Actual result.
- Evidence location.
- Cleanup result.
- Final status.

Allowed statuses:

- PASS — expected behavior demonstrated with evidence.
- FAIL — observed behavior contradicts the expected result.
- BLOCKED — a required precondition or safe execution path is unavailable.
- NOT RUN — not yet executed.

Do not mark an item PASS based only on source-code inspection or an automated test result.

## 13. Phase completion criteria

Phase 3.8.9 is accepted only when:

- All required P1 checks are PASS.
- All approved P2 workflows are PASS.
- P3 items are either validated in an isolated environment or explicitly documented as BLOCKED with a risk decision.
- P4 restore verification is PASS or formally BLOCKED with an accepted operational risk.
- No real user account or production data was unintentionally modified.
- No unresolved critical security issue remains.
- Evidence and deviations are recorded.
- The final acceptance report clearly distinguishes PASS, FAIL, BLOCKED, and NOT RUN.

## 14. Current planning status

This document is a plan, not an execution record.

Known evidence from source and test inventory:
- JWT key configuration and inactive-account Access Token validation tests exist.
- Refresh token replay, family revocation, logout, and concurrency integration tests exist.
- Email verification, resend rate limiting, and outbox integration tests exist.
- Dispatcher retry and provider failure unit tests exist.
- Production Config Tree and default-disabled email scheduler/provider behavior have been inspected.

Still requiring runtime evidence:
- Actual production JWT key readability and successful login.
- `/auth/me` behavior in production.
- Dedicated test-account refresh/logout workflow.
- Workspace isolation and RBAC behavior.
- Controlled verification email delivery and resend rate limiting.
- Outbox dispatch behavior under the deployed configuration.
- Service recovery evidence.
- Independent backup restore verification.

No production workflow has been declared accepted by this planning document.
