# Phase 3.8.9 — Production Application Workflow Acceptance Report

- Phase: 3.8.9
- Report status: NOT ACCEPTED
- Execution date: 2026-12-28 (UTC)
- Environment: AffiliateOS production VPS
- VPS: `2.24.118.248` (`srv1694105`)
- Project directory on VPS: `/opt/affiliateos`
- Production API: `https://affiliateos.lingdongtrading.com/api/v1`
- Backend container: `affiliateos-production-backend-1`
- Backend image: `affiliateos-backend:production`
- Backend image ID: `sha256:576f79ace6ec081232a641b4249c9dea16fd1252e3443b59c33710d4ca7cffda`
- Backend container start: `2026-12-27T15:10:02.245445248Z`
- Operator: Project operator
- Related plan: `phase-3.8.9-application-workflow-plan.md`
- Related infrastructure report: `phase-3.8.8-go-live-acceptance.md`

This report records the production evidence inspected during Phase 3.8.9.
It does not replace the acceptance plan or the Phase 3.8.8 infrastructure
report.

## 1. Executive Summary

**Overall decision: NOT ACCEPTED — CRITICAL GAPS REMAIN.**

Production infrastructure and several read-only application configuration
checks are healthy. However, application workflow acceptance is incomplete.

Two substantive gaps prevent acceptance:

1. Workspace isolation and runtime RBAC enforcement are not implemented
   in the inspected request authorization paths. The database contains
   role and permission seed data, but the application source inspection
   found no business-request authorization path that consumes workspace
   membership or role permissions.
2. A complete, verified production database backup process was not found.
   The inspected dump archive contains only a public-schema ACL entry and
   does not contain database tables or data. No automated AffiliateOS
   database backup task was identified.

Additional production workflows remain blocked because the approved
dedicated production test identity has not yet been created, and Resend
provider delivery and scheduler dispatch have not yet been enabled or
tested. The approved backup target is a separate directory on the same
VPS with seven-day retention; backup implementation and isolated restore
verification remain incomplete.

No real user account or production database content was intentionally
modified during this acceptance work. No production restore, migration,
restart, destructive test, email dispatch, or credential reset was performed.

## 2. Status Definitions and Evidence Limitations

Statuses follow the Phase 3.8.9 plan:

- **PASS** — expected behavior demonstrated with evidence.
- **FAIL** — observed behavior contradicts the expected result.
- **BLOCKED** — a required precondition or safe execution path is unavailable.
- **NOT RUN** — not yet executed.

Source-code inspection and automated test inventory are recorded as
supporting evidence. They are not treated as proof that a production
workflow passed.

Evidence references in this report point to the Phase 3.8.9 execution
transcript and the named source/configuration files. A separate immutable
evidence bundle has not been created.

## 3. Safety Boundaries and Execution Controls

The following restrictions were observed:

- No real user account was created, modified, locked, disabled, or deleted.
- No production password or credential was reset.
- No production database rows were intentionally changed.
- No production schema migration was executed.
- No production refresh-token replay or forced family revocation was tested.
- No production email was manually dispatched.
- No Resend provider or outbox scheduler setting was enabled.
- No production database restore was attempted.
- No production service restart or intentional outage was performed.
- No firewall, SSH, Nginx, TLS, or Docker topology change was performed.

The production VPS package updates and required reboot remain deferred until
the application acceptance work and its follow-up decisions are complete.

## 4. JWT Keys, Authentication, and Access Tokens

### 4.1 JWT key loading and runtime configuration

- Level: P1
- Status: PASS

Evidence:

- Production Backend container was running and healthy.
- Both mounted JWT key files were readable by the application process:
  - `/run/secrets/jwt/jwt-private.pem`
  - `/run/secrets/jwt/jwt-public.pem`
- Private and public key validity checks succeeded.
- RSA public key size was 3072 bits.
- Production environment referenced the mounted key paths through
  `AFFILIATEOS_JWT_PRIVATE_KEY_PATH` and
  `AFFILIATEOS_JWT_PUBLIC_KEY_PATH`.
- Production profile required these environment variables rather than
  relying on local development key defaults.
- Host key files were mounted read-only into the Backend container.
- Key material and private key contents were not included in this report.

Expected result:

Production JWT signing and verification key files are valid, readable by
the application, and supplied through the intended secret mount.

Actual result:

The read-only key and configuration checks succeeded.

Cleanup:

No changes were made.

### 4.2 Production login and authenticated identity lookup

- Level: P2
- Status: BLOCKED

Evidence:

- Anonymous `GET /api/v1/auth/me` returned HTTP 401.
- Malformed Bearer token requests returned HTTP 401.
- Production `users` table contained zero rows.
- No dedicated production test identity was available.

Expected result:

An approved dedicated test identity can log in, obtain an access token,
and successfully retrieve its authenticated identity through `/auth/me`.

Actual result:

The anonymous authentication boundary was verified, but successful
production login and authenticated identity lookup could not be tested
without creating or using a dedicated account.

Preconditions and safety:

No production account was created. A dedicated test identity and controlled
test procedure require a separate approved plan.

Cleanup:

Not applicable; no identity was created.

### 4.3 Inactive-account Access Token rejection

- Level: P2
- Status: BLOCKED

Supporting source evidence:

- `ActiveUserAccessTokenValidator` checks the current account state against
  the database and fails closed if the lookup fails.
- Only `ACTIVE` accounts are accepted.
- The inspected account-state logic rejects non-active states, including
  `PENDING_VERIFICATION`, `LOCKED`, `DISABLED`, and `DELETED`.

Expected result:

An already-issued access token is rejected immediately after its account
becomes non-active.

Actual result:

The enforcement implementation was inspected, but no production account
state transition or token test was performed.

Cleanup:

No account state was changed.

## 5. Refresh Token Rotation, Replay, and Logout

### 5.1 Production persistence and configuration inspection

- Level: P1
- Status: PASS

Evidence:

- Production PostgreSQL was healthy.
- Production Flyway schema history showed successful migrations through V9.
- Refresh-session table structure, constraints, and indexes were inspected.
- `refresh_sessions` contained zero rows.
- Source inspection confirmed opaque refresh tokens, SHA-256 token hashes,
  token-family relationships, and transactional rotation logic.
- Source inspection confirmed family-root locking before current-token
  locking, and family revocation on detected replay.
- No raw refresh-token field was identified in the persistence entity.

Expected result:

Production persistence structures and the deployed database schema support
the intended refresh-session model.

Actual result:

The production schema and relevant persistence structures were present.
No production refresh-session workflow was executed.

Cleanup:

No database changes were made.

### 5.2 Rotation, replay detection, logout, and session independence

- Level: P2
- Status: BLOCKED

Expected result:

An approved dedicated identity can rotate a refresh token, reject a
consumed token, log out, and preserve an unrelated independent session.

Actual result:

No dedicated production test identity or refresh session existed.
No production token rotation, replay, or logout test was performed.

Cleanup:

Not applicable; no test session was created.

### 5.3 Replay and concurrency stress

- Level: P3
- Status: BLOCKED

Existing integration tests cover replay, family revocation, logout, and
concurrency behavior. Production replay or concurrency stress was not run.
These tests must be validated in an isolated environment and recorded
separately before this item can be considered validated.

## 6. Workspace Isolation and RBAC

### 6.1 Database role and permission initialization

- Level: P1
- Status: PASS

Evidence:

- Production database contained three system roles.
- Production database contained twelve permissions.
- The role-permission relation contained 27 rows.
- OWNER had 12 permissions.
- ADMIN had 10 permissions.
- MEMBER had 5 permissions.
- Production `workspace_memberships` contained zero rows.
- Production `users` contained zero rows.

Expected result:

The expected system role and permission seed data is present.

Actual result:

The role and permission seed data was present and the counts matched the
inspected role matrix.

Cleanup:

No database changes were made.

### 6.2 Runtime Workspace isolation and authorization enforcement

- Level: P1
- Status: FAIL

Evidence:

Source inspection found:

- `WorkspaceMembershipRepository` is used by registration code to persist
  the initial OWNER membership.
- No business-request path was found using membership lookup to authorize
  workspace access.
- No request-level workspace context or authorization enforcement path
  was found in the inspected application source.
- No method-level permission enforcement annotations or equivalent
  permission checks were found.
- `Role.getPermissions()` was not found in an application request
  authorization path.

Expected result:

Authenticated requests must be authorized against the active workspace,
membership state, and the permissions assigned to the user's role.

Actual result:

The database RBAC model and seed data exist, but the inspected application
request paths do not enforce Workspace isolation or role permissions.

Impact:

This is an application authorization implementation gap, not merely a
missing production test identity. It is a critical issue for any
multi-workspace or multi-user production use.

Cleanup:

No source code or production configuration was changed during acceptance.

### 6.3 Live Workspace isolation and RBAC workflow

- Level: P2
- Status: BLOCKED

A dedicated test identity and non-sensitive test workspaces were not
available. No production authorization workflow was executed.

This BLOCKED test does not override the FAIL recorded above. The source
inspection already identified the missing runtime enforcement path.

## 7. Email Verification and Resend Rate Limiting

### 7.1 Production configuration boundary

- Level: P1
- Status: PASS

Evidence:

- Production provider type defaults to `mock`.
- Resend defaults to disabled.
- The email outbox scheduler defaults to disabled.
- The verification-page URL defaults to empty.
- No production Compose override enabling Resend or the scheduler was found.
- Config Tree contains the outbox encryption and resend rate-limit
  HMAC-key configuration files.
- No provider API key was identified in the inspected Config Tree filenames.
- No secret values were printed.

Expected result:

Real email delivery and scheduled outbox dispatch remain disabled unless
explicitly and securely configured.

Actual result:

The inspected production configuration retained safe disabled defaults.

Cleanup:

No email configuration or secret was changed.

### 7.2 Controlled verification email and resend workflow

- Level: P2
- Status: BLOCKED

Expected result:

A dedicated test identity and controlled recipient can complete verification,
and resend rate limiting behaves as expected.

Actual result:

The user has approved the dedicated test identity
albert.shuai.ai@gmail.com and its use for controlled production acceptance.
The account has not yet been created. Real delivery has not been enabled
or tested.

Cleanup:

No email was sent and no account was created.

## 8. Email Outbox, Provider, Dispatcher, and Retry

### 8.1 Provider and scheduler configuration

- Level: P1
- Status: PASS

Evidence:

- The production provider default is `mock`.
- Resend enablement defaults to `false`.
- Outbox scheduler enablement defaults to `false`.
- The inspected provider configuration rejects inconsistent or incomplete
  Resend activation settings.
- The scheduler configuration is conditional on its explicit enabled flag.
- No production provider or scheduler activation change was made.

Expected result:

Production email dispatch cannot be unintentionally activated by the
inspected default configuration.

Actual result:

The provider and scheduler remained disabled from real delivery.

Cleanup:

No changes were made.

### 8.2 Production dispatch, provider failure, and retry workflow

- Level: P2
- Status: BLOCKED

Expected result:

A controlled test event is dispatched using the deployed provider
configuration, and provider failure/retry behavior is demonstrated safely.

Actual result:

The user has approved Resend and Scheduler activation for controlled
acceptance. Neither has yet been enabled. Real provider delivery and
scheduled dispatch were not tested. No manual dispatch was triggered.

Cleanup:

No dispatch was initiated.

### 8.3 Isolated provider failure and retry validation

- Level: P3
- Status: BLOCKED

Unit and integration test evidence exists in the project, but a separate
isolated-environment execution record was not produced as part of this
production acceptance.

## 9. Application Logs, Service Health, and Recovery

### 9.1 Production service health and log inspection

- Level: P1
- Status: PASS

Evidence:

- Backend, PostgreSQL, and Redis containers were running and healthy.
- Container restart counts were zero during the inspected snapshot.
- Backend Docker healthcheck was passing.
- Local Backend actuator health returned HTTP 200 with status UP.
- Readiness and liveness health groups returned UP.
- Public Actuator access was not exposed through Nginx.
- Historical Redis `NOPERM` errors occurred before the Redis ACL correction
  and subsequent Redis container start.
- No `NOPERM` errors were found after that Redis start.
- Two DNS errors occurred at Redis startup and were followed by a successful
  Redis reconnection.
- No further startup/recovery error pattern was found in the inspected
  post-start log window.

Expected result:

Production services remain healthy, relevant historical errors are
understood, and no continuing failure pattern is present in the inspected
logs.

Actual result:

The inspected service and log evidence met these conditions.

Operational follow-up:

Redis emitted a `vm.overcommit_memory` warning. No sysctl change or reboot
was performed during acceptance.

Cleanup:

No service restart or configuration change was performed.

### 9.2 Production restart or recovery execution

- Level: P2
- Status: NOT RUN

No production restart, outage, or recovery action was needed or approved.
The plan explicitly prohibits restarting services merely to satisfy the
checklist.

A future recovery action requires a separate impact assessment and explicit
approval.

## 10. Backup and Restore Verification

### 10.1 Backup process, destination, retention, and access controls

- Level: P1
- Status: FAIL

Approved target policy (not yet implemented):

- Store complete PostgreSQL backups in a dedicated directory on the same
  VPS, separate from the live PostgreSQL Docker data volume.
- Retain backups for seven days and remove expired backups through a
  controlled retention task.
- Define and enforce restrictive ownership, file permissions, encryption,
  integrity verification, monitoring, and failure alerting.
- This same-VPS design separates backup files from the database volume
  but does not protect against VPS or host-disk failure.

Evidence:

- No automated AffiliateOS database backup timer or cron task was found
  in the inspected VPS locations.
- The only matching system timer was `dpkg-db-backup.timer`, which backs
  up package database information rather than the AffiliateOS database.
- No documented AffiliateOS backup policy, retention policy, or independent
  backup destination was found in the inspected local `infra/` repository.
- The PostgreSQL data directory is backed by a Docker named volume.
  A persistent data volume is not, by itself, a verified backup.
- `/var/backups/affiliateos/` contained an archive named
  `affiliateos-pre-flyway-20261227T145914Z.dump` and a SHA-256 file.
- The archive SHA-256 check succeeded.
- The archive format and header were valid.
- `pg_restore` inspection found one TOC entry: a public-schema ACL.
- Archive object counts were: one ACL entry, zero tables, zero table data,
  zero sequences, zero constraints, and zero indexes.
- The production database contained 12 public tables and nine successful
  Flyway migrations.

Expected result:

A documented, protected, complete database backup exists, with a defined
destination, retention, encryption, access controls, and integrity evidence.

Actual result:

The inspected archive is not a complete database backup. No automated
AffiliateOS database backup process or complete backup policy was found.

Impact:

Production database recovery capability has not been demonstrated.
The existing archive must not be represented as a complete database backup.

Cleanup:

The archive was inspected without restoring it. Temporary inspection files
were removed. No production database changes were made.

### 10.2 Restore to an isolated destination

- Level: P4
- Status: BLOCKED

Approved target: restore to an isolated PostgreSQL instance/database and
separate storage path on the same VPS. Never overwrite or modify the live
production database. This provides workload isolation, not an independent
host failure domain.

Expected result:

A complete backup is restored to an independent isolated destination,
and database availability, schema version, and selected non-sensitive
records are verified without touching the live database.

Actual result:

No complete backup artifact exists yet, and the approved same-VPS
isolated restore target has not yet been provisioned or validated.

Safety decision:

No restore was attempted. Restoring over the live database is prohibited.

Cleanup:

No recovery destination or production resource was created or modified.

## 11. Acceptance Status Matrix

| Acceptance item | Level | Status |
|---|---:|---|
| JWT key loading and runtime configuration | P1 | PASS |
| Production login and authenticated `/auth/me` | P2 | BLOCKED |
| Inactive-account Access Token rejection in production | P2 | BLOCKED |
| Refresh persistence schema and structures | P1 | PASS |
| Refresh rotation, replay, logout, session independence | P2 | BLOCKED |
| Refresh replay and concurrency stress in isolation | P3 | BLOCKED |
| Role and permission seed data | P1 | PASS |
| Runtime Workspace isolation and RBAC enforcement | P1 | FAIL |
| Live Workspace/RBAC workflow | P2 | BLOCKED |
| Email provider and scheduler safe defaults | P1 | PASS |
| Controlled verification email and resend workflow | P2 | BLOCKED |
| Outbox dispatch and provider retry in production | P2 | BLOCKED |
| Isolated provider failure and retry validation | P3 | BLOCKED |
| Production service health and log inspection | P1 | PASS |
| Production restart/recovery execution | P2 | NOT RUN |
| Complete backup process and artifact | P1 | FAIL |
| Independent restore verification | P4 | BLOCKED |

## 12. Outstanding Risks and Required Follow-up

### 12.1 Critical: Workspace isolation and RBAC enforcement

Priority: FIRST — implement and validate this before the backup work.

Required before multi-user or multi-workspace production use:

- Implement request-level workspace context resolution.
- Enforce active membership and membership status.
- Enforce role permissions on protected operations.
- Add negative tests for cross-workspace access and insufficient permissions.
- Validate the behavior in an isolated environment before any controlled
  production acceptance.

This is an application implementation gap and must not be waived as a
missing test identity.

### 12.2 Critical: Production database backup and recovery

Priority: SECOND — start after the RBAC implementation and its required
isolation tests have been completed.

Approved backup policy:

- Store backups in a dedicated directory on the same VPS, separate from
  the PostgreSQL Docker data volume.
- Retain backups for seven days.
- Do not require off-site storage or object storage for this approved scope.

Required implementation and validation:

- Produce a complete PostgreSQL backup artifact.
- Define encryption, restrictive access controls, monitoring, and failure
  alerting.
- Verify backup integrity and document the retention mechanism.
- Restore to an isolated PostgreSQL target on the same VPS, without
  touching the live database.
- Verify schema version and selected non-sensitive records.
- Document recovery responsibilities and recovery objectives.

The same-VPS design retains a host-level failure risk. The approved policy
does not mean the backup job or restore capability already exists.
Implementation and activation require a separately reviewed operational
change.

### 12.3 Dedicated production workflow identities

The user has approved creating the following dedicated production test
identity:

- Email: albert.shuai.ai@gmail.com
- Purpose: controlled login, Access Token, Refresh, Logout, Workspace/RBAC,
  and email verification acceptance.
- The account must be created only after RBAC implementation and backup
  work are completed.
- Capture initial state, define stop conditions, and record all test actions.
- Clean up the dedicated test account and related test data after acceptance.
- Never use a real customer account or expose credentials/tokens.

Approval to create this identity has been granted; account creation and
workflow execution remain pending.

### 12.4 Email delivery activation

The user has approved enabling Resend and Scheduler for controlled
production acceptance, including real email delivery to the approved
test identity.

Execution remains pending until the RBAC and backup work are completed.
Before activation:

- Verify the Resend sender identity.
- Verify that the provider secret is securely mounted and access-controlled.
- Restrict the controlled recipient to albert.shuai.ai@gmail.com.
- Validate provider configuration and a controlled delivery before enabling
  scheduled dispatch.
- Verify Outbox dispatch, failure handling, retry behavior, and logs.
- Disable test-only configuration and clean up test data after acceptance.

Approval has been granted; provider activation, real delivery, and scheduler
execution have not yet occurred.

### 12.5 Host package updates and reboot

The VPS package maintenance and reboot-required state remain deferred.
Do not perform them as part of this application workflow acceptance.

## 13. Final Acceptance Decision

**Phase 3.8.9: NOT ACCEPTED — CRITICAL GAPS REMAIN.**

Reasons:

- A critical runtime Workspace/RBAC authorization implementation gap was
  identified.
- A complete production database backup process and artifact were not
  demonstrated.
- P2 production workflows remain blocked because the approved test
  identity has not been created and Resend/Scheduler have not been enabled.
- P3 isolated validation and P4 same-VPS isolated restore validation remain
  incomplete.

Positive evidence:

- Production JWT key loading and key-file permissions passed read-only
  runtime verification.
- Production Backend, PostgreSQL, and Redis were healthy during inspection.
- JWT anonymous-access boundaries behaved as expected.
- Refresh persistence structures and RBAC seed data were present.
- Email provider and scheduler retained safe disabled defaults.
- Historical Redis ACL errors were no longer present after the observed
  correction and Redis restart.
- No destructive production operation or real-user mutation was performed.

Approved follow-up scope:

1. Implement and validate Workspace isolation and runtime RBAC.
2. Implement the approved same-VPS PostgreSQL backup policy with seven-day
   retention and validate an isolated restore.
3. Create the approved dedicated test identity, then enable Resend and
   Scheduler for controlled production workflow acceptance.

These approvals are limited to the stated scope and execution order. They
do not authorize unrelated production changes, overwriting the live
database, service restart, or host reboot.

Phase 3.8.9 may be reconsidered only after the critical implementation and
backup gaps are addressed, required isolated tests and restore evidence are
recorded, and the approved production workflows have been executed with
results and cleanup documented.
