# Production Configuration & Operational Runbook

## 1. Scope

This document describes production configuration and operational requirements
for AffiliateOS Backend.

Production configuration consists of:

- `application.yaml`: shared application defaults.
- `application-production.yaml`: production-specific overrides.
- Spring Config Tree: externally mounted application secrets.
- Environment variables: deployment-specific connection settings and secret paths.

Production secrets must never be committed to Git or copied into the container image.

## 2. Activate the Production Profile

Activate the profile explicitly:

```bash
SPRING_PROFILES_ACTIVE=production

For a packaged application:

Bash
java -jar affiliateos-backend.jar

For a container deployment, inject SPRING_PROFILES_ACTIVE=production
through the deployment platform.

The production configuration imports:

纯文本
configtree:${AFFILIATEOS_CONFIGTREE_LOCATION:/run/secrets/app-config/}

The default application secret directory is:

纯文本
/run/secrets/app-config/

Set AFFILIATEOS_CONFIGTREE_LOCATION if a different absolute directory is used.
The directory must exist and be readable before application startup.
The import is mandatory: a missing directory causes startup to fail.

3. Required Environment Variables

The following variables must be supplied by the deployment platform.

Variable

	

Purpose




SPRING_DATASOURCE_URL

	

Production JDBC URL




SPRING_DATASOURCE_USERNAME

	

Database username




SPRING_DATA_REDIS_HOST

	

Redis hostname




SPRING_DATA_REDIS_PORT

	

Redis port




AFFILIATEOS_JWT_PRIVATE_KEY_PATH

	

Private PEM file path




AFFILIATEOS_JWT_PUBLIC_KEY_PATH

	

Public PEM file path

These properties intentionally have no development fallback in the production
profile. Missing values must be treated as deployment configuration errors.

Additional variables:

Variable

	

Default

	

Purpose




AFFILIATEOS_CONFIGTREE_LOCATION

	

/run/secrets/app-config/

	

Config Tree directory




SERVER_PORT

	

8080

	

HTTP server port




AFFILIATEOS_EMAIL_PROVIDER_TYPE

	

mock

	

Email provider type




AFFILIATEOS_RESEND_ENABLED

	

false

	

Enable Resend provider




AFFILIATEOS_RESEND_FROM

	

empty

	

Verified sender address




AFFILIATEOS_RESEND_CONNECT_TIMEOUT

	

3s

	

Resend connection timeout




AFFILIATEOS_RESEND_REQUEST_TIMEOUT

	

10s

	

Resend request timeout




AFFILIATEOS_EMAIL_VERIFICATION_PAGE_URL

	

empty

	

Verification page URL




AFFILIATEOS_EMAIL_OUTBOX_SCHEDULER_ENABLED

	

false

	

Enable outbox scheduler




AFFILIATEOS_EMAIL_OUTBOX_SCHEDULER_FIXED_DELAY

	

5s

	

Scheduler interval

Supply the AES encryption key and resend rate-limit HMAC key through Config
Tree files, not through legacy environment-variable configuration.

4. Config Tree Secret Files

Create these files inside the configured application secret directory:

```text
/run/secrets/app-config/
├── affiliateos.secrets.database-password
├── affiliateos.secrets.redis-password
├── affiliateos.identity.email-outbox-encryption.key
├── affiliateos.identity.email-outbox-encryption.key-version
├── affiliateos.identity.email-verification.resend-rate-limit.hmac-key
└── affiliateos.identity.email-provider.resend.api-key
```

The filenames map directly to Spring property names.

4.1 Email outbox AES encryption key

File:

affiliateos.identity.email-outbox-encryption.key

Requirements:

Standard Base64 encoding.

Decoded value must be exactly 32 bytes (AES-256).

Keep the original key in an approved secret manager or secure backup.

Never put key material in source control, image layers, logs, or deployment manifests.

The encryptor uses AES/GCM/NoPadding, a 12-byte nonce, and a 128-bit
authentication tag. The outbox and user identifiers are included as
authenticated additional data.

4.2 Encryption key version

File:

affiliateos.identity.email-outbox-encryption.key-version

Requirements:

Non-empty value.

Maximum 50 characters.

Identifies the active encryption key version.

The current implementation supports decryption only with the configured
active key version. It does not support historical multi-key decryption or
an online key-rotation workflow.

Do not replace the active AES key in place.

Before rotating this key, implement and validate a migration/re-encryption
strategy that preserves access to existing encrypted outbox payloads.

4.3 Email verification rate-limit HMAC key

File:

affiliateos.identity.email-verification.resend-rate-limit.hmac-key

Requirements:

Standard Base64 encoding.

Decoded value must contain at least 32 bytes.

Keep it stable across application restarts and instances.

Back it up securely.

Changing this key can change the identifiers used by the resend rate limiter.
Plan any replacement deliberately.

4.4 Resend API key

File:

affiliateos.identity.email-provider.resend.api-key

This secret is required when Resend delivery is activated. Keep it outside
environment-variable dumps, container images, source control, and logs.

4.5 Secret file handling

Use the exact expected secret bytes. Avoid unintended whitespace or trailing
newline characters in Base64 values.

Mount the Config Tree directory read-only where supported. Restrict access
to the application identity and authorized operators.

5. JWT Key Files

JWT signing keys are separate from the application Config Tree.

Recommended mount layout:

纯文本
/run/secrets/jwt/
├── jwt-private.pem
└── jwt-public.pem

Set:

纯文本
AFFILIATEOS_JWT_PRIVATE_KEY_PATH=/run/secrets/jwt/jwt-private.pem
AFFILIATEOS_JWT_PUBLIC_KEY_PATH=/run/secrets/jwt/jwt-public.pem

Requirements:

Use a matching RSA public/private key pair.

RSA keys must be at least 2048 bits.

Never include the private key in the image or Git repository.

Mount key files read-only.

Restrict host-side permissions to the deployment identity.

Ensure the application process can read both files.

The backend container runs as non-root UID/GID 10001. Secret mounts must
grant that identity the minimum required read access.

Do not bake development .secrets files into a production image.

6. Database and Redis
Database

Configure a production PostgreSQL endpoint using:

SPRING_DATASOURCE_URL

SPRING_DATASOURCE_USERNAME

affiliateos.secrets.database-password

Use a dedicated application database identity with only the privileges
required at runtime. Keep migration privileges separate from normal runtime
privileges.

The production profile explicitly configures:

YAML
spring:
  jpa:
    open-in-view: false
    hibernate:
      ddl-auto: none
  flyway:
    enabled: false

The application runtime must not perform schema migrations.

Redis

Configure:

SPRING_DATA_REDIS_HOST

SPRING_DATA_REDIS_PORT

affiliateos.secrets.redis-password

Use an authenticated production Redis deployment and protect network access
between the application and Redis. Do not expose Redis publicly.

7. Database Migration and Release Procedure

Flyway is disabled in the production application profile intentionally.

Schema changes must be handled as a separate, controlled release operation:

Review the migration and its compatibility with the current application.

Verify a recent recoverable database backup.

Execute migrations using a dedicated migration job or release step.

Confirm migration completion and schema version.

Deploy the application version compatible with that schema.

Verify application health and critical workflows.

Do not enable Flyway in the normal application runtime as a shortcut.

Do not run production migration procedures against development databases.

8. Email Delivery Activation

Email delivery is deliberately safe by default:

Provider type: mock

Resend enabled: false

Outbox scheduler enabled: false

Keep these defaults during development, initial deployment, and smoke testing.

Before activating real delivery:

Confirm the sender domain and sender address are verified with Resend.

Create and securely mount the Resend API key Config Tree file.

Set AFFILIATEOS_EMAIL_PROVIDER_TYPE=resend.

Set AFFILIATEOS_RESEND_ENABLED=true.

Set AFFILIATEOS_RESEND_FROM to the verified sender address.

Set AFFILIATEOS_EMAIL_VERIFICATION_PAGE_URL to the intended verification
page URL. It must use HTTPS and pass the application's URL validation.

Validate the verification URL and end-to-end verification flow.

Test delivery with controlled recipients before enabling normal traffic.

Enable AFFILIATEOS_EMAIL_OUTBOX_SCHEDULER_ENABLED=true only after
provider configuration, monitoring, and operational ownership are confirmed.

Do not assume that setting the provider type alone activates delivery.
The provider and scheduler have separate activation switches.

Delivery semantics

Outbox delivery is designed for reliable asynchronous processing, not
exactly-once external delivery.

A provider may accept a message while the application fails before recording
the successful transition. A retry can therefore produce duplicate delivery.

Operational procedures and user-facing email flows must tolerate possible
duplicate messages. Monitor retry volume, failed messages, and provider errors.

9. Container and Secret Mount Requirements

The production container:

Runs as UID/GID 10001, not root.

Must not contain .env, .secrets, private keys, API keys, or production
Config Tree contents.

Receives configuration and secret files at runtime.

Should use read-only secret mounts.

Must have read access to required mounted files as UID 10001.

Do not pass secret values as Docker build arguments.

Do not copy secret files into the image during build.

Avoid placing secret values directly in shell command history, process
arguments, CI logs, or deployment manifests. Prefer the deployment platform's
secret manager and protected injection mechanism.

10. Startup and Health Verification

Before starting:

Confirm the production profile is active.

Confirm all required environment variables are present.

Confirm Config Tree and JWT secret mounts exist.

Confirm UID 10001 can read the required files.

Confirm database and Redis connectivity.

Confirm email delivery and scheduler settings are intentional.

After starting, verify:

纯文本
GET /actuator/health
GET /api/v1/system/status

Both endpoints were verified during the isolated container startup validation
for Phase 3.6.1.

Also inspect application startup logs for configuration, database, Redis,
and JWT initialization errors.

Health endpoints are not a substitute for checking critical business workflows.

11. Monitoring and Logging Hygiene

Monitor at minimum:

Application availability and restart frequency.

Database connectivity and connection pool health.

Redis connectivity and latency.

Authentication and authorization failures.

Email outbox pending, retry, and failed message counts.

Resend provider failures and request latency.

Disk capacity and container resource usage.

Never log:

Passwords or API keys.

JWTs, refresh tokens, or email verification tokens.

Private key contents.

AES or HMAC key material.

Decrypted email payloads or sensitive message bodies.

Use correlation identifiers and non-sensitive event metadata for diagnostics.
Restrict access to operational logs and monitoring systems.

12. Backup, Rollback, and Incident Response

Maintain recoverable backups of:

Production PostgreSQL data.

Required encryption and signing secrets.

Secret-manager configuration and access policies.

Deployment configuration and the last known-good application image.

Back up secrets securely and separately from ordinary database backups.

A rollback must consider both application compatibility and database schema
compatibility. Do not assume that rolling back the container also reverses
a database migration.

For suspected secret exposure:

Restrict access and preserve relevant audit evidence.

Identify the affected secret and dependent services.

Follow the corresponding credential/key rotation procedure.

Review access logs and application activity.

Restore service only after validating the replacement configuration.

Do not rotate the email outbox AES key by simply replacing its Config Tree file.
The current implementation requires a separately designed migration and
re-encryption process for safe rotation.

13. Production Readiness Checklist
Production profile explicitly activated.
Required database and Redis environment variables injected.
Config Tree directory exists and is mounted read-only.
AES-256 Base64 key provisioned and backed up securely.
Encryption key version provisioned.
Rate-limit HMAC key provisioned and backed up securely.
JWT key pair provisioned outside the container image.
UID/GID 10001 can read all required mounted files.
Database runtime identity has least-privilege permissions.
Database migrations handled by a separate release step.
Email provider remains MOCK unless real delivery is explicitly approved.
Resend activation and scheduler activation are separately reviewed.
Verification URL uses HTTPS and passes application validation.
Health endpoints and critical workflows verified.
Backups, monitoring, rollback, and incident procedures established.
