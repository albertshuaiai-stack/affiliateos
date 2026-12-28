# Production Deployment, Rollback, and Recovery Runbook

## 1. Purpose and Operational Safety

This runbook defines controlled production deployment, upgrade, rollback,
backup, restore, and incident recovery procedures for AffiliateOS.

It complements `production-configuration.md`, which remains the source of
truth for production configuration, secrets, and security requirements.

### 1.1 Mandatory Safety Rules

- Execute production procedures only with the explicitly selected production
  environment file and production Compose file.
- Never use the development `infra/.env` for production operations.
- Verify the target Compose project and database before every state-changing
  operation.
- Do not run production migrations against a development database.
- Never run `docker compose down -v` as a deployment or recovery shortcut.
- Never remove or recreate production named volumes as a routine operation.
- Never expose passwords, private keys, encryption keys, or ACL credentials
  in shell arguments, command output, logs, or Git.
- Require an approved maintenance window and recovery plan for database
  replacement or point-in-time recovery.
- Preserve logs, audit evidence, and failed migration state during incidents.

The production Compose project uses the name `affiliateos-production`.
Its persistent volumes are:

- `affiliateos_production_postgres_data`
- `affiliateos_production_redis_data`

Treat both as production data. Do not delete them during routine deployment,
rollback, or troubleshooting.

## 2. Production Deployment Variables

Run commands from the repository root.

Set the path to the approved production environment file:

```bash
export PRODUCTION_ENV_FILE=/absolute/path/to/production.env
```

The file must be provisioned through the approved production secret process.
Do not copy development values into it.

Use this Compose file for all production operations:

`-f infra/compose.production.yaml` followed by `-f infra/compose.vps.yaml`

Before any operation, verify the selected configuration:

```bash
test -r "$PRODUCTION_ENV_FILE"

docker compose \
  --env-file "$PRODUCTION_ENV_FILE" \
  -f infra/compose.production.yaml \
  -f infra/compose.vps.yaml \
  config --quiet

docker compose \
  --env-file "$PRODUCTION_ENV_FILE" \
  -f infra/compose.production.yaml \
  -f infra/compose.vps.yaml \
  config --services
```

Review the resolved configuration through an approved secure process.
Do not publish rendered configuration because it may contain sensitive values.

Expected normal services are PostgreSQL, Redis, and Backend.
The migration service is available only when the migration profile is enabled.

## 3. First Production Deployment
### 3.1 Provision Production Dependencies

Before deploying the application:

Provision the production host and Docker runtime.

Provision the production environment file.

Provision PostgreSQL bootstrap credentials through a protected file.

Provision the dedicated migrator credential through a protected file.

Provision Redis ACL credentials and the ACL file.

Provision the Backend Config Tree directory.

Provision the JWT key directory.

Provision and securely back up all required encryption, signing, and HMAC
secrets.

Verify file ownership, permissions, and readability by the corresponding
container processes.

Required host-side paths are supplied through the production Compose
environment variables. Do not substitute guessed paths.

The Redis ACL file must be readable by the Redis container process.
Do not assume the Backend UID/GID applies to Redis.

### 3.2 Start PostgreSQL and Redis

Validate the production Compose configuration first.

Start only the infrastructure services:

```bash
docker compose \
  --env-file "$PRODUCTION_ENV_FILE" \
  -f infra/compose.production.yaml \
  -f infra/compose.vps.yaml \
  up -d postgres redis
```

Verify service status and health:

```bash
docker compose \
  --env-file "$PRODUCTION_ENV_FILE" \
  -f infra/compose.production.yaml \
  -f infra/compose.vps.yaml \
  ps
```

Do not continue until PostgreSQL and Redis report healthy.

### 3.3 Provision PostgreSQL Roles

Execute infra/postgres/production-roles.sql as an approved database
administrator connected to the intended production database.

The role script:

Creates or enforces affiliateos_owner.

Creates or enforces affiliateos_migrator.

Creates or enforces affiliateos_app.

Allows the migrator to explicitly assume the owner role.

Prevents the application role from inheriting owner privileges.

Does not provision or change role passwords.

Provision all LOGIN credentials separately through the production secret
process.

Do not use affiliateos_app as a database administrator or migration user.

### 3.4 Establish a Recoverable Backup

Before the first migration, create a PostgreSQL backup using the procedure
in Section 6.

Verify the archive and preserve it outside the PostgreSQL data volume.
Do not proceed if the backup cannot be read or its integrity cannot be
verified.

### 3.5 Build and Validate the Release Image

Build the intended Backend release image:

```bash
docker compose \
  --env-file "$PRODUCTION_ENV_FILE" \
  -f infra/compose.production.yaml \
  -f infra/compose.vps.yaml \
  build backend
```

Record the exact image ID and digest before deployment.
Preserve the previous known-good image for rollback.

The current production Compose configuration uses the image tag
affiliateos-backend:production. This tag is mutable. Do not treat the tag
alone as an immutable release identifier.

### 3.6 Execute the Migration Job

Review every migration and its compatibility with the current and intended
Backend versions.

Run the dedicated migration service:

```bash
docker compose \
  --env-file "$PRODUCTION_ENV_FILE" \
  -f infra/compose.production.yaml \
  -f infra/compose.vps.yaml \
  --profile migration \
  run --rm migration
```

The migration service:

Uses the Backend release image.

Connects as affiliateos_migrator.

Reads its password from the mounted password file.

Explicitly executes SET ROLE affiliateos_owner.

Does not depend on Redis or the normal Backend service.

A non-zero exit status means the release migration failed.
Do not deploy Backend after a failed migration.

Inspect the failure and database state before deciding on any retry.
Do not delete Flyway history, manually mark migrations successful, or assume
that a partially completed migration is safe to rerun.

After successful migration:

Verify Flyway schema history.

Execute infra/postgres/production-roles.sql again as an approved
database administrator.

Verify application grants for newly created objects.

Confirm the intended Backend version supports the resulting schema.

### 3.7 Start Backend

Only after successful migration and compatibility verification:

```bash
docker compose \
  --env-file "$PRODUCTION_ENV_FILE" \
  -f infra/compose.production.yaml \
  -f infra/compose.vps.yaml \
  up -d backend
```

Verify service health:

```bash
docker compose \
  --env-file "$PRODUCTION_ENV_FILE" \
  -f infra/compose.production.yaml \
  -f infra/compose.vps.yaml \
  ps
```

Verify the application endpoints through the approved local access path:

```http
GET /actuator/health
GET /api/v1/system/status
```

Also inspect startup logs for configuration, database, Redis, and JWT
initialization errors.

Health endpoints alone do not prove that critical business workflows work.
Run the approved smoke tests before declaring the release successful.

## 4. Routine Release and Upgrade

Every release must have an identified application version and a reviewed
database compatibility range.

Before deployment:

Identify the current Backend image ID/digest.

Identify the target release image ID/digest.

Review migration scripts and their operational impact.

Verify a recent recoverable PostgreSQL backup.

Verify that the current application and any rollback-eligible application
versions are compatible with the migration plan.

Confirm the maintenance and recovery plan.

Validate the production Compose configuration.

Follow the controlled sequence:

Build and identify the target release image.

Start or retain the currently deployed Backend as appropriate for the
reviewed migration compatibility plan.

Execute the dedicated Migration Job.

Verify Flyway history and database role grants.

Deploy the compatible Backend image.

Verify health endpoints and critical workflows.

Record the release image digest, schema version, and deployment result.

### 4.1 Expand-and-Contract Changes

Prefer backward-compatible expand-and-contract migrations.

An expand migration should preserve compatibility with the currently
deployed application when the release plan requires old and new application
versions to coexist.

A contract migration may remove or change old structures only after
confirming that no active or rollback-eligible application version depends
on them.

Do not widen a schema compatibility range merely to bypass a deployment
failure.

If a migration requires downtime or cannot support coexistence, explicitly
schedule a maintenance window and stop application writes as required by
the reviewed migration plan.

## 5. Application Rollback

Application rollback and database rollback are separate operations.

An application rollback is permitted only when the target Backend version
supports the schema currently present in the database.

### 5.1 Decision Checks

Before rolling back:

Identify the currently deployed image digest.

Identify the exact previous known-good image digest.

Inspect the current Flyway schema version.

Verify the previous Backend version's declared schema compatibility
range.

Confirm that required configuration and secrets remain compatible.

Obtain release operator approval.

If schema compatibility cannot be established, do not roll back the
application. Prefer a reviewed forward-fix release.

### 5.2 Restore the Previous Image

The current Compose file references the mutable tag
affiliateos-backend:production.

Use the recorded previous image ID to restore that tag only after verifying
the exact image locally and obtaining approval.

Set PREVIOUS_IMAGE_ID to the previously recorded image ID after approval.

Example:

```bash
test -n "${PREVIOUS_IMAGE_ID:-}"
docker image inspect "$PREVIOUS_IMAGE_ID"
docker image tag "$PREVIOUS_IMAGE_ID" affiliateos-backend:production
```

Then deploy the Backend service:

```bash
docker compose \
  --env-file "$PRODUCTION_ENV_FILE" \
  -f infra/compose.production.yaml \
  -f infra/compose.vps.yaml \
  up -d --no-build backend
```

Verify the running image ID, service health, and critical workflows.

Do not run the Migration Job as part of an application-only rollback unless
a separately reviewed release plan explicitly requires it.

Do not remove the current or previous release image until the rollback
window has expired and retention requirements have been satisfied.

## 6. PostgreSQL Backup

PostgreSQL is the authoritative store for persistent application data.

Use PostgreSQL's custom archive format so the backup can be inspected and
restored with PostgreSQL utilities.

### 6.1 Create a Backup

Choose a protected backup directory outside the repository and outside the
PostgreSQL data volume.

Example:

```bash
export BACKUP_DIR=/absolute/path/to/protected-backups
export BACKUP_FILE="$BACKUP_DIR/affiliateos-$(date -u +%Y%m%dT%H%M%SZ).dump"

install -d -m 0700 "$BACKUP_DIR"
umask 077
```

Run pg_dump inside the PostgreSQL container and write the archive to the
host-side backup file:

```bash
docker compose \
  --env-file "$PRODUCTION_ENV_FILE" \
  -f infra/compose.production.yaml \
  -f infra/compose.vps.yaml \
  exec -T postgres \
  sh -ec 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc' \
  > "$BACKUP_FILE"
```

The command uses the PostgreSQL container's configured bootstrap database
user and database. Protect the resulting archive as sensitive production
data.

Check the command exit status and ensure the output file is non-empty.

### 6.2 Validate and Record the Backup

Inspect the archive using the PostgreSQL container's client.
Require PostgreSQL 16 client utilities and stream the archive through stdin:

```bash
set -euo pipefail

PG_RESTORE_VERSION="$(docker compose \
  --env-file "$PRODUCTION_ENV_FILE" \
  -f infra/compose.production.yaml \
  -f infra/compose.vps.yaml \
  exec -T postgres pg_restore --version)"

printf '%s\n' "$PG_RESTORE_VERSION" | grep -Eq '\(PostgreSQL\) 16\.'

docker compose \
  --env-file "$PRODUCTION_ENV_FILE" \
  -f infra/compose.production.yaml \
  -f infra/compose.vps.yaml \
  exec -T postgres pg_restore --list - \
  < "$BACKUP_FILE" > "$BACKUP_FILE.list"

test -s "$BACKUP_FILE.list"
```

Calculate a checksum:

```bash
sha256sum "$BACKUP_FILE" > "$BACKUP_FILE.sha256"
```

Store the archive, checksum, and backup metadata in the approved protected
backup location.

Record at minimum:

Backup timestamp.

Production database identity.

PostgreSQL server version.

Application release image digest.

Flyway schema version.

Backup file size and checksum.

Backup operator and verification result.

A successful pg_dump and archive listing do not replace a restore test.
Perform restore drills into a separate target database or isolated
environment according to the recovery schedule.

### 6.3 Backup Retention

Apply the organization's approved retention, encryption, access control,
off-host replication, and deletion policies.

Do not store production database backups in the Git repository or ordinary
application directories.

## 7. PostgreSQL Restore and Recovery

A database restore is a high-impact recovery operation.

It may discard production writes made after the backup. Obtain explicit
approval, establish a maintenance window, and document the recovery point
before proceeding.

### 7.1 Select and Verify the Recovery Point

Identify the incident and required recovery point.

Select a backup known to predate the incident or corruption.

Verify its checksum.

Inspect its archive listing.

Confirm the backup's PostgreSQL version and schema version.

Identify the Backend version compatible with the restored schema.

Determine how writes after the backup will be handled.

Never assume that the newest backup is the correct recovery point.

### 7.2 Restore Into a Separate Target First

Do not overwrite the active production database as the first restore test.

Provision a separate target database or isolated PostgreSQL recovery
instance with an approved administrator.

Provision the required roles and credentials through the approved process.
Review ownership, ACL, extension, and role restoration requirements before
running pg_restore.

Use PostgreSQL 16 client utilities on the restore host.
The target connection must use a libpq-compatible PostgreSQL URI,
not a JDBC URL, and must not contain a password.
libpq reads the password from the protected PGPASSFILE.

Provision the password file through the approved secret-delivery process.
It must contain only the required recovery-target credential.
The delivery process must set its permissions to 0600 before use.

Set the target connection to the separately provisioned recovery database.
Never point this variable at the active production database.

```bash
set -euo pipefail

export PGPASSFILE=/absolute/path/to/production.pgpass

test -f "$PGPASSFILE"
test -r "$PGPASSFILE"
test "$(stat -c '%a' "$PGPASSFILE")" = 600

pg_restore --version | grep -Eq '\(PostgreSQL\) 16\.'

test -n "${APPROVED_TARGET_DATABASE_URL:-}"
case "$APPROVED_TARGET_DATABASE_URL" in
  postgresql://*|postgres://*) ;;
  *)
    echo "Recovery target must be a PostgreSQL URI." >&2
    exit 1
    ;;
esac

test -s "$VERIFIED_BACKUP_FILE"
```

Example restore into the approved separate recovery database:

```bash
pg_restore \
  --exit-on-error \
  --verbose \
  --dbname="$APPROVED_TARGET_DATABASE_URL" \
  "$VERIFIED_BACKUP_FILE"
```

The target connection must identify the separate recovery database, not
the active production database.

The restore operator must explicitly review object ownership and privilege
handling. Do not blindly restore production role definitions or passwords
from an archive.

### 7.3 Validate the Restored Database

Before any production cutover:

Confirm that the restore completed without errors.

Inspect Flyway schema history.

Verify expected tables, indexes, constraints, and sequences.

Verify PostgreSQL roles and application grants.

Verify critical data and representative records.

Verify that the selected Backend version supports the restored schema.

Run application smoke tests against the isolated recovery target.

Document the recovery point and any lost or reconciled writes.

Only switch production traffic after explicit approval and a reviewed
cutover plan.

Keep the original production database and its data volume intact until
recovery has been validated and the retention decision has been approved.

### 7.4 Point-in-Time Recovery

A point-in-time recovery requires a separately configured and verified
PostgreSQL base-backup and WAL archiving strategy.

The current Compose configuration alone does not establish a complete
point-in-time recovery capability.

Do not claim a specific recovery point objective or recovery time objective
until backup frequency, WAL retention, off-host storage, restore procedures,
and recovery drills have been established and measured.

## 8. Redis Backup and Recovery

Redis currently uses append-only persistence:

--appendonly yes

Data directory /data

Named volume affiliateos_production_redis_data

The application currently uses Redis for email verification resend rate
limiting. The rate limiter uses HMAC-derived keys scoped to:

affiliateos:identity:email-verification:resend:*

The Redis ACL restricts the application user to this key pattern and the
commands required by the limiter.

Redis rate-limit state is operational security state, not a substitute for
PostgreSQL business data.

### 8.1 Redis Recovery

Preserve the Redis AOF and its associated data files using an approved
consistent backup or storage snapshot procedure.

Do not copy live persistence files without a consistency plan.

When Redis data is unavailable:

Determine whether the AOF is recoverable.

Preserve the original Redis data and incident evidence.

Restore into an isolated Redis instance or separate data location first.

Validate Redis startup and ACL configuration.

Verify the application can connect and execute its rate-limit workflow.

Monitor resend rate limiting after recovery.

If rate-limit state is lost, counters may restart from zero. Assess the
temporary security impact and apply additional monitoring or operational
controls as appropriate.

Do not expose Redis publicly or disable ACL authentication to bypass a
recovery problem.

### 8.2 Redis ACL and HMAC Secrets

Back up the Redis ACL file and credentials separately from Redis data.

The email verification resend rate limiter also depends on its HMAC key.
Preserve this key through the approved secret backup process.

Changing or losing the HMAC key changes the derived Redis key names and can
make previously stored counters unreachable. Treat key rotation as a
security-relevant change and assess its impact on rate limiting.

## 9. Secrets and Configuration Recovery

Back up required secrets independently from database and Redis backups.

The recovery inventory must include, where applicable:

PostgreSQL bootstrap credential.

PostgreSQL migrator credential.

PostgreSQL application credential.

Redis ACL file and credentials.

JWT private and public keys.

Email outbox AES encryption key.

Email verification resend rate-limit HMAC key.

Config Tree contents and metadata.

Production environment configuration.

Secret-manager configuration and access policies.

Restrict backup access and encrypt secret backups using the approved
secret-management process.

Do not place decrypted secrets in ordinary database backups, Git, Docker
images, or deployment logs.

### 9.1 Key Rotation

Follow the documented rotation procedure for each key.

Do not rotate the email outbox AES key by simply replacing its Config Tree
file. The current implementation requires a separately designed migration
and re-encryption process.

After restoring secrets, verify file permissions, container readability,
key identity, and dependent service initialization.

If a secret may have been exposed, follow the incident response procedure
rather than merely restoring the old secret.

## 10. Migration Failure and Database Incidents

If a Migration Job exits unsuccessfully:

Stop the release.

Do not deploy the target Backend.

Preserve migration logs and relevant audit evidence.

Inspect Flyway history and the actual database state.

Determine whether the migration partially applied DDL or data changes.

Obtain a reviewed recovery or forward-fix plan.

Verify a recoverable backup before any destructive remediation.

Never:

Delete Flyway schema history to force a retry.

Manually mark a migration successful without an approved repair plan.

Run an unreviewed database downgrade.

Assume a partially completed migration can be safely rerun.

Recreate the production database or its volume as a shortcut.

Prefer a reviewed forward-fix migration when the database can be safely
repaired without restoring an earlier backup.

If restore is required, follow Section 7.

## 11. Incident Response and Service Verification

For suspected compromise, data corruption, or prolonged service failure:

Assign an incident owner.

Restrict affected access where necessary.

Preserve logs, audit evidence, database state, and relevant images.

Identify affected services, secrets, and data.

Decide whether the incident requires application rollback, forward-fix,
credential rotation, or database recovery.

Obtain the required approvals.

Execute the selected recovery procedure.

Verify the application and critical workflows.

Record the incident timeline and follow-up actions.

After recovery, verify at minimum:

PostgreSQL connectivity and schema compatibility.

Redis connectivity and rate-limit behavior.

JWT key loading and authentication.

Email provider and outbox configuration.

/actuator/health.

/api/v1/system/status.

Critical authentication and authorization workflows.

Application logs and service restart behavior.

Do not declare recovery complete solely because containers are running or
health endpoints return success.

### 11.1 TLS Certificate Renewal and Deploy Hook

The production VPS uses Certbot with Nginx as the host-level reverse proxy.

Certbot renewal is scheduled through the systemd timer. After a certificate is successfully renewed, the global deploy hook performs the following operations:

1. Append execution output to `/var/log/letsencrypt/deploy-hook.log`.
2. Run `nginx -t` to validate the complete Nginx configuration.
3. Reload Nginx only when the configuration test succeeds.
4. Apply a 15-second timeout to each Nginx validation and reload operation.

The deploy hook is installed at:

`/etc/letsencrypt/renewal-hooks/deploy/10-nginx-reload`

The version-controlled source is:

`infra/certbot/10-nginx-reload`

When updating the hook, review the repository source first, then deploy
that exact file to the VPS using root ownership and mode `700`.
Keep the log file owned by `root:root` with mode `600`.
Validate the deployed script with `bash -n` after installation.

The hook and log file must retain restrictive permissions:

- Hook: `root:root`, mode `700`.
- Log: `root:root`, mode `600`.

Do not store certificate private keys or other secrets in Git or application images.

#### Renewal Monitoring

Inspect the renewal timer:

    systemctl status certbot.timer --no-pager
    systemctl list-timers certbot.timer --no-pager

After an actual successful certificate renewal, inspect the deploy hook log:

    tail -80 /var/log/letsencrypt/deploy-hook.log

A successful hook execution should contain:

    SUCCESS: nginx configuration validated and reloaded

Also verify Nginx service status and the externally accessible HTTPS application endpoint.

If the hook reports an error:

- Inspect the hook log and Nginx configuration.
- Verify Nginx service health.
- Do not bypass the configuration test or manually replace certificate files.
- Resolve the failure and verify HTTPS before declaring certificate renewal operations healthy.

Do not repeatedly invoke certificate renewal merely to test the hook. Use the scheduled renewal process for subsequent operational verification.

A successful historical Certbot dry-run does not prove that a subsequently modified deploy hook has executed successfully. Record the actual hook execution result separately.

## 12. Recovery Decision Guide

| Incident | Preferred action | Avoid |
|---|---|---|
| Backend regression, schema compatible | Roll back to verified image | Database downgrade |
| Migration failure | Stop release, inspect state, reviewed forward-fix or recovery | Blind migration retry |
| Database corruption | Isolated restore validation, approved cutover | Overwriting active data immediately |
| Redis data loss | Recover AOF or rebuild rate-limit state with controls | Treating Redis as PostgreSQL backup |
| Secret exposure | Restrict access and rotate affected secrets | Restoring a potentially compromised secret |
| Configuration error | Correct and validate configuration | Disabling security controls |

## 13. Operational Records and Release Completion

### 13.1 JSONL Deployment Audit Events

The VPS deployment event recorder provides structured operational
records of release and recovery milestones. It supplements, and does not
replace, this runbook's validation steps, approval requirements, or
operator records.

The recorder is installed on the VPS at:

```bash
/usr/local/sbin/affiliateos-record-event
```

Its repository source is `infra/deployment-audit/record-event.sh`.
Do not execute the VPS installation path on a development workstation
unless that host has been explicitly provisioned with the recorder.

Use one `AFFILIATEOS_DEPLOYMENT_ID` for the entire release or recovery.
It must contain 1–80 characters from letters, digits, underscore,
period, and hyphen. Each event receives its own recorder-generated UUID
in `event_id`.

Set optional metadata only when verified:

- `AFFILIATEOS_RELEASE_VERSION`
- `AFFILIATEOS_IMAGE_ID`
- `AFFILIATEOS_IMAGE_DIGEST`
- `AFFILIATEOS_SCHEMA_BEFORE`
- `AFFILIATEOS_SCHEMA_AFTER`
- `AFFILIATEOS_BACKUP_ID`
- `AFFILIATEOS_APPROVAL_REF`

The recorder accepts exactly two positional arguments:
`EVENT_TYPE RESULT`. Optional metadata is read from the environment.

Example (replace illustrative values with verified values):

```bash
export AFFILIATEOS_DEPLOYMENT_ID="release-2026-12-27-001"
export AFFILIATEOS_RELEASE_VERSION="1.2.3"

/usr/local/sbin/affiliateos-record-event deployment_started started
/usr/local/sbin/affiliateos-record-event image_validated success
```

Record events only for steps that actually occur:

- Release or recovery begins: `deployment_started started`.
- Target image validation: `image_validated success` or `failure`.
- Applicable backup verification: `backup_verified success` or `failure`.
- Migration job begins: `migration_started started`.
- Migration succeeds: `migration_completed success`.
- Migration fails: `migration_failed failure`.
- Backend start is initiated: `backend_started started`.
- Backend start outcome: `backend_started success` or `failure`.
- Final release verification: `deployment_verified success` or `failure`.
- Release is deliberately abandoned: `deployment_aborted aborted`.
- Rollback begins: `rollback_started started`.
- Rollback succeeds: `rollback_completed success`.
- Rollback fails: `rollback_failed failure`.

Do not emit events for steps that do not apply. Use `skipped` only
when an applicable optional step was deliberately not performed.
A failed migration remains a release-stopping condition under Section
3.6; audit recording does not change that requirement.

When known, include verified metadata through its matching environment
variable. Record schema versions using `AFFILIATEOS_SCHEMA_BEFORE` and
`AFFILIATEOS_SCHEMA_AFTER`. `AFFILIATEOS_APPROVAL_REF` is only an
opaque reference to approval obtained through the established process;
it does not request, grant, or enforce approval.

If recording an event fails, note the failure in the operator's
operational record and follow the applicable runbook decision gate.
A recorder failure does not itself trigger or authorize a migration,
deployment, restart, or rollback, and is not an approval mechanism.
It does not override an existing safety gate: a failed migration still
prevents deployment of the Backend.

Never place passwords, private keys, access tokens, API keys, database
credentials, connection strings, or secret environment values in
event fields or command-line arguments.

For each production release or recovery, record:

Operator and approval reference.

Deployment timestamp.

Previous and target Backend image IDs/digests.

Flyway schema version before and after deployment.

Backup identifier and verification result.

Compose configuration validation result.

Migration Job exit status.

Health and smoke-test results.

Rollback or recovery actions, if any.

Outstanding risks and follow-up work.

A production release is complete only after the deployed application,
database schema, configuration, secrets, and critical workflows have been
verified together.
