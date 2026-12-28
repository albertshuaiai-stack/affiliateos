# Phase 3.8.8 — Production Go-Live Acceptance

**Project:** AffiliateOS  
**Phase:** 3.8.8 — Production Go-Live Acceptance  
**Acceptance snapshot:** 2026-12-28 00:51:37 UTC  
**Production host:** `srv1694105` (`2.24.118.248`)  
**Production API:** https://affiliateos.lingdongtrading.com

---

## 1. Acceptance Scope and Verdict

This report records the production infrastructure checks and operational
maintenance performed during Phase 3.8.8.

### 1.1 Acceptance decision

| Area | Decision | Evidence status |
|---|---|---|
| Production infrastructure | PASS | Verified |
| Docker runtime and service health | PASS | Verified |
| PostgreSQL production schema | PASS | Verified |
| Redis runtime and healthcheck | PASS | Verified after repair |
| Nginx reverse proxy and HTTPS | PASS | Verified |
| Public API reachability | PASS | Verified |
| Certbot deploy-hook source and permissions | PASS | Verified |
| Actual execution of the new deploy hook | PENDING | Awaiting a real certificate renewal |
| Critical application workflow acceptance | PENDING | Not completed in this phase |
| Host package maintenance and reboot | PENDING | Maintenance window required |
| Overall application Go-Live | CONDITIONAL | Not declared fully accepted |

**Decision:** Production infrastructure acceptance is passed based on the
evidence recorded below. This is not a declaration that all AffiliateOS
application workflows have completed production acceptance.

### 1.2 Scope boundaries

This phase validates the deployed production infrastructure and records
outstanding application-level acceptance work.

It does not authorize or perform:
- Application feature changes.
- Database reset, restore, or destructive migration.
- PostgreSQL or Redis volume deletion.
- Legacy Ads Runner restart, migration, or port changes.
- Host package upgrades or reboot.
- Certificate renewal dry-runs for the purpose of generating deploy-hook logs.
- Git staging, commit, or push.

---

## 2. Production Environment Snapshot

Snapshot time: `2026-12-28T00:51:37+00:00`

Production host:
- Hostname: `srv1694105`
- Public IPv4: `2.24.118.248`
- API hostname: `affiliateos.lingdongtrading.com`

### 2.1 Production containers

The following container states were observed:

| Container | Image | State | Published ports |
|---|---|---|---|
| `affiliateos-production-backend-1` | `affiliateos-backend:production` | Up, healthy | `127.0.0.1:18081 -> 8080/tcp` |
| `affiliateos-production-postgres-1` | `postgres:16-alpine` | Up, healthy | None |
| `affiliateos-production-redis-1` | `redis:7.4-alpine` | Up, healthy | None |

PostgreSQL and Redis are not published on host interfaces.
The Backend is published only on the host loopback interface.

### 2.2 Host services

The following systemd services were active at the snapshot:

- Docker
- Nginx
- Certbot timer
- `ads_runner.service`

The legacy Ads Runner is an existing independent business service.
It was not restarted, migrated, or reconfigured as part of this phase.

---

## 3. Docker Runtime and Isolation

Previously collected Docker inspection evidence established:

### 3.1 Backend

- Image: `affiliateos-backend:production`
- Container user: `10001:10001`
- Restart policy: `unless-stopped`
- Published endpoint: `127.0.0.1:18081 -> 8080/tcp`
- Application configuration bind mount: read-only
- JWT secret bind mount: read-only

### 3.2 PostgreSQL

- Image: `postgres:16-alpine`
- No host port binding
- Bootstrap password bind mount: read-only
- Persistent data volume: `affiliateos_production_postgres_data`

### 3.3 Redis

- Image: `redis:7.4-alpine`
- No host port binding
- Redis ACL file bind mount: read-only
- Persistent data volume: `affiliateos_production_redis_data`

### 3.4 Network and secret handling

- Production services use the `affiliateos_production_network` Docker bridge network.
- Database and Redis are not directly exposed through host-published ports.
- Backend configuration, JWT material, PostgreSQL bootstrap password, and Redis ACL
  are supplied through host-managed secret/configuration files.
- Inspected secret mounts were read-only.
- Secret values were not included in this report.

The PostgreSQL and Redis container inspection did not establish an explicit
container user override. No claim about their effective process UID is made here.

---

## 4. PostgreSQL and Flyway

Production PostgreSQL checks previously completed:

- PostgreSQL version: `16.16`
- Database: `affiliateos`
- Database connectivity: accepting connections
- `public.flyway_schema_history`: present
- Successful production migrations: V1 through V9
- Failed migration count: `0`
- Recorded migration installer: `affiliateos_owner`

Recorded migration versions:

| Version | Description |
|---|---|
| V1 | create workspace tables |
| V2 | create identity tables |
| V3 | create rbac tables |
| V4 | create security sessions and audit |
| V5 | refine workspace owner permissions |
| V6 | create email verification and outbox tables |
| V7 | reliable email outbox state model |
| V8 | backfill email outbox claim count |
| V9 | grant flyway history read access |

### 4.1 Database role observations

The following role properties were observed:

| Role | Superuser | Create DB | Create role | Login |
|---|---:|---:|---:|---:|
| `affiliateos_bootstrap` | Yes | Yes | Yes | Yes |
| `affiliateos_app` | No | No | No | Yes |
| `affiliateos_migrator` | No | No | No | Yes |
| `affiliateos_owner` | No | No | No | No |

**Outstanding review:** `affiliateos_bootstrap` has elevated privileges.
Its intended operational use and whether it is excluded from normal application
and migration runtime credentials must be reviewed. No privilege changes were
made during this phase.

No database credentials are recorded in this report.

---

## 5. Redis Healthcheck Defect and Repair

### 5.1 Observed defect

The previous Redis Docker healthcheck invoked `redis-cli` as the `healthcheck`
ACL user without supplying authentication.

The Redis ACL configuration requires clients to authenticate. The previous
command could return an authentication error while `redis-cli` still returned
a successful process exit code. This could produce a false-positive Docker
healthcheck.

### 5.2 Repair

The healthcheck was changed to use a non-secret probe value through
`REDISCLI_AUTH`, then require the exact `PONG` response:

```yaml
healthcheck:
  test:
    - CMD-SHELL
    - 'REDISCLI_AUTH=affiliateos-healthcheck-probe redis-cli --user healthcheck --no-auth-warning ping | grep -qx PONG'
  interval: 10s
  timeout: 5s
  retries: 5
  start_period: 10s
```

The healthcheck ACL user is configured with nopass; the probe value is
not a production credential.

### 5.3 Validation and deployment

The following checks were completed:

Positive authenticated probe returned PONG.

Negative unauthenticated probe did not pass the exact-PONG check.

Local production Compose configuration passed native Docker Compose validation.

VPS production Compose configuration passed native Docker Compose validation.

The fully resolved production Compose configuration was validated.

Local and VPS infra/compose.production.yaml SHA-256 hashes matched:

d3bfb988fd05037e41ef00ea818c0082b5e6e44cc743a2c68157c802c47b2a92

Only the Redis service was recreated.

Redis returned to healthy.

Redis persistent volume remained affiliateos_production_redis_data.

PostgreSQL and Backend were not recreated or restarted.

Their previously observed container start times remained unchanged.

The legacy Ads Runner remained active.

Backend API and readiness/liveness checks passed after the repair.

Result: Redis healthcheck repair deployed and verified.

This was an operational maintenance repair, not a new application release.
No deployment audit event was fabricated for it.

## 6. Nginx, HTTPS, TLS and Certbot
### 6.1 Nginx

Nginx service: active

nginx -t: successful

HTTP requests redirect to HTTPS.

HTTPS API requests reach the Backend through the reverse proxy.

Actuator endpoints are not publicly exposed.

### 6.2 TLS certificate

Observed certificate:

Subject: CN=affiliateos.lingdongtrading.com

Issuer: Let's Encrypt, YE1

Not before: 2026-12-27 11:56:44 UTC

Not after: 2027-03-27 11:56:43 UTC

Certbot timer was enabled and active.

A previous certbot renew --dry-run with deploy hooks had succeeded.
No further dry-run was performed for this acceptance snapshot.

### 6.3 Deploy hook

Version-controlled source:

infra/certbot/10-nginx-reload

VPS installation:

/etc/letsencrypt/renewal-hooks/deploy/10-nginx-reload

The local and VPS hook SHA-256 hashes matched:

fcdff17a7747cc5a82ff462adf9cb156d532676c68fedd8941f8cde56bc0f4ba

VPS file metadata:

Owner: root:root

Mode: 700

Size: 576 bytes

VPS log:

/var/log/letsencrypt/deploy-hook.log

Owner: root:root

Mode: 600

Size at inspection: 0 bytes

Static shell syntax validation passed locally and on the VPS.
The hook implementation tests Nginx configuration before reloading Nginx,
with bounded command execution time.

Pending evidence: The current log is empty. The new hook has not yet produced
an observed execution record. Its actual execution should be verified during
the next genuine certificate renewal. Do not trigger an unnecessary dry-run
solely to populate this log.

## 7. Public API and Actuator Exposure

The following endpoint checks were completed:

| Request | Observed result |
|---|---|
| Public HTTPS `/api/v1/system/status` | HTTP 200, status UP |
| Public HTTP `/api/v1/system/status` | HTTP 301 to HTTPS |
| Public `/actuator/health` | HTTP 404 |
| Internal `/actuator/health` | HTTP 200, status UP |
| Internal `/actuator/health/readiness` | HTTP 200, status UP |
| Internal `/actuator/health/liveness` | HTTP 200, status UP |
| Local Backend `/api/v1/system/status` | HTTP 200, status UP |

The Actuator responses exposed the health groups and overall status.
This report does not claim that the public API exposes component-level
database or Redis health details.

Separate PostgreSQL connectivity, Redis ping, container health, and API
checks provide supporting infrastructure evidence.

## 8. Legacy Ads Runner Non-Interference

The existing service:

ads_runner.service

was observed active and enabled.

It is an independent legacy business service and is not the AffiliateOS
Backend container.

The service was not stopped, restarted, migrated, or reconfigured during
this phase. Its existing listener on port 8080 must not be mistaken for
the AffiliateOS Backend listener.

Continue to preserve its existing runtime and port configuration unless
a separately approved change explicitly addresses that legacy service.

## 9. Security and Deployment Boundaries

The following boundaries were preserved:

PostgreSQL and Redis have no host-published ports.

Backend is bound to host loopback on port 18081.

Backend secret/configuration mounts are read-only.

PostgreSQL bootstrap password and Redis ACL mounts are read-only.

JWT and other secret values were not printed into this report.

No database reset or volume deletion was performed.

No host package upgrade or reboot was performed.

No legacy Ads Runner restart or reconfiguration was performed.

No new application image release or Flyway migration was performed as part
of the Redis healthcheck repair.

No Git add, commit, or push was performed as part of report preparation.

### 9.1 Deployment audit

The deployment audit recorder and JSONL audit process are documented in
the production deployment runbook.

The Redis healthcheck correction was an operational maintenance action,
not a new release or recovery event. No deployment_verified event or
other release event was recorded for this repair.

This report is an acceptance record and does not replace the production
deployment audit log.

## 10. Outstanding Risks and Maintenance
### 10.1 Host package updates and reboot

At the latest host snapshot:

REBOOT_REQUIRED=YES

UPGRADABLE_PACKAGE_COUNT=82

No packages were upgraded and no reboot was performed.

Required follow-up: Review available package updates, assess service impact,
schedule a maintenance window, confirm backups and recovery readiness, then
perform the approved update/reboot procedure separately.

### 10.2 Elevated bootstrap role

The affiliateos_bootstrap role has superuser, createdb, createrole, and login
privileges.

Required follow-up: Confirm the role's intended use and verify that normal
Backend and migration runtime credentials do not use this elevated role.
Any privilege reduction must be separately designed and approved.

### 10.3 Certbot deploy-hook execution

The hook source, deployment path, permissions, and static syntax were verified.
The log remains empty.

Required follow-up: Verify the log after the next genuine certificate
renewal. Do not force a renewal or run another dry-run merely to create evidence.

### 10.4 Application workflow acceptance

Infrastructure health does not prove that all application workflows work.
The application-level acceptance items in Section 11 remain open.

## 11. Application Workflow Acceptance Checklist

The following production workflow checks remain pending in this phase:

Verify production JWT private/public key loading without exposing key material.
Verify login and /api/v1/auth/me using an approved test account.
Verify access-token rejection when the account is no longer ACTIVE.
Verify refresh-token rotation and replay protection under the approved test plan.
Verify logout behavior and session invalidation.
Verify workspace and RBAC authorization boundaries.
Verify email verification and resend rate limiting.
Verify email Outbox dispatch configuration and provider behavior.
Verify safe handling of provider failures and retry behavior.
Verify application logs and service recovery behavior.
Verify the approved backup and recovery procedure without destructive
operations against production data.

These items must be tested using an approved production test plan and
non-sensitive test data. Do not use real customer accounts or expose
credentials in command output.

Completion of this checklist should be recorded separately before declaring
full application Go-Live acceptance.

## 12. Final Acceptance Decision

As of 2026-12-28 00:51:37 UTC:

Production infrastructure acceptance: PASS.

Redis healthcheck repair: DEPLOYED AND VERIFIED.

Nginx, TLS, public API, and service health: PASS.

Certbot deploy-hook source and permissions: VERIFIED.

Actual execution of the new deploy hook: PENDING.

Application workflow acceptance: PENDING.

Host package maintenance and reboot: PENDING.

Overall AffiliateOS application Go-Live: CONDITIONAL — NOT FULLY ACCEPTED.

This report records the evidence available at the stated snapshot time.
Any subsequent deployment, configuration change, certificate renewal,
package update, reboot, or application workflow test should be recorded
as a separate dated operational event or acceptance update.
