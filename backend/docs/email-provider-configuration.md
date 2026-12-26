# Email Provider Configuration

## 1. Overview

AffiliateOS supports two email providers:

- `mock`: Uses `MockEmailProvider`. It does not send real email.
- `resend`: Uses the Resend HTTP API to deliver email.

Provider selection and automatic outbox scheduling are independent.

The defaults are:

| Setting | Default |
|---|---|
| Email provider | `mock` |
| Resend enabled | `false` |
| Outbox scheduler enabled | `false` |
| Outbox scheduler fixed delay | `5s` |

**Real automatic email delivery requires both Resend and the outbox scheduler to be enabled and correctly configured.**

Enabling either one alone does not activate automatic real email delivery.

## 2. Resend Provider Requirements

Resend can be selected only when all of the following conditions are satisfied:

1. `AFFILIATEOS_EMAIL_PROVIDER_TYPE=resend`
2. `AFFILIATEOS_RESEND_ENABLED=true`
3. A non-empty Resend API key is provided.
4. A non-empty sender address is provided.

Invalid combinations or missing required credentials cause application startup to fail rather than silently falling back to another provider.

The sender address must be authorized and verified in the Resend account.

## 3. Environment Variables

The environment-variable tables below describe local and development
configuration. Production deployments deliver sensitive values through
Spring Config Tree under `/run/secrets/app-config/` (or the configured
secret directory).

Production secret filenames:

| Secret | Config Tree filename |
|---|---|
| Resend API key | `affiliateos.identity.email-provider.resend.api-key` |
| Rate-limit HMAC key | `affiliateos.identity.email-verification.resend-rate-limit.hmac-key` |
| Outbox AES-256 key | `affiliateos.identity.email-outbox-encryption.key` |
| Outbox key version | `affiliateos.identity.email-outbox-encryption.key-version` |

Non-secret settings such as provider type, enablement, sender address,
verification URL, timeouts, and scheduler settings may still use environment
variables. Do not deliver production credentials or cryptographic keys
through environment variables.

### 3.1 Provider and Resend

| Environment variable | Description | Default |
|---|---|---|
| `AFFILIATEOS_EMAIL_PROVIDER_TYPE` | Provider type: `mock` or `resend` | `mock` |
| `AFFILIATEOS_RESEND_ENABLED` | Enables Resend provider configuration | `false` |
| `AFFILIATEOS_RESEND_API_KEY` | Resend API key | Empty |
| `AFFILIATEOS_RESEND_FROM` | Verified sender address | Empty |
| `AFFILIATEOS_RESEND_CONNECT_TIMEOUT` | HTTP connection timeout | `3s` |
| `AFFILIATEOS_RESEND_REQUEST_TIMEOUT` | HTTP request timeout | `10s` |

Timeout values must be positive durations.

### 3.2 Email Verification

| Environment variable | Description | Default |
|---|---|---|
| `AFFILIATEOS_EMAIL_VERIFICATION_PAGE_URL` | Frontend verification page URL | Empty |
| `AFFILIATEOS_EMAIL_VERIFICATION_RATE_LIMIT_HMAC_KEY` | Base64-encoded HMAC key for resend rate-limit identifiers | Empty |

The verification token TTL is currently configured in application YAML as `24h`.

The verification page URL must be configured for verification email composition. It must use HTTPS and have the exact path `/verify-email`, without user information, query parameters, or a fragment. The token is appended as a URL fragment parameter. The current implementation does not enforce a separate frontend Origin allowlist; the configured verification page URL determines the destination.

The rate-limit HMAC key must be valid standard Base64 and decode to at least 32 bytes. An empty, missing, or invalid key fails configuration validation.

**Startup requirement:** The rate-limit configuration is unconditional. This key must be configured before application startup, even when using Mock mode and when the outbox scheduler is disabled.

The current rate-limit defaults are:

| Limit | Default | Window |
|---|---:|---|
| Per email address | 3 requests | 1 hour |
| Per IP address | 10 requests | 1 hour |

Both request limits and their time windows must be positive. The limits are enforced using Redis.

### 3.3 Email Outbox Encryption

| Environment variable | Description | Default |
|---|---|---|
| `AFFILIATEOS_EMAIL_OUTBOX_ENCRYPTION_KEY` | Base64-encoded AES-256 encryption key | Empty |
| `AFFILIATEOS_EMAIL_OUTBOX_ENCRYPTION_KEY_VERSION` | Identifier for the configured encryption key version | Empty |

The encryption key must decode from Base64 to exactly 32 bytes. Both the key and its version must be configured for the application to initialize the outbox encryption component.

**Startup requirement:** The encryption configuration is unconditional and creates the encryptor bean during application startup. Both values are therefore required even when using Mock mode and when the outbox scheduler is disabled.

The current implementation uses AES-256-GCM, a 12-byte nonce, and a 128-bit authentication tag. Outbox ID and user ID are authenticated as associated data.

The current implementation supports one configured key version. It does not provide multi-version historical-key decryption or an online key-rotation procedure. Do not replace an active encryption key without a separately designed migration and re-encryption strategy.

### 3.4 Outbox Scheduler

| Environment variable | Description | Default |
|---|---|---|
| `AFFILIATEOS_EMAIL_OUTBOX_SCHEDULER_ENABLED` | Enables automatic outbox scheduling | `false` |
| `AFFILIATEOS_EMAIL_OUTBOX_SCHEDULER_FIXED_DELAY` | Delay between scheduled executions | `5s` |

The fixed delay must be a positive duration.

The scheduler is conditionally configured. Spring Scheduling is enabled for this scheduler only when the scheduler setting is `true`.

The scheduled method has no configured `initialDelay`. Do not assume that the first execution waits for one full fixed-delay interval after application startup.

### 3.5 Retry and Dispatcher Defaults

The following properties currently have Java defaults. They are not mapped to environment variables in the current `application.yaml`.

| Configuration property | Default | Description |
|---|---:|---|
| `affiliateos.identity.email-outbox.retry.max-attempts` | `5` | Maximum delivery attempts |
| `affiliateos.identity.email-outbox.retry.initial-delay` | `30s` | Initial retry delay |
| `affiliateos.identity.email-outbox.retry.max-delay` | `1h` | Maximum retry delay |
| `affiliateos.identity.email-outbox.dispatcher.batch-size` | `10` | Maximum messages in a dispatcher batch |
| `affiliateos.identity.email-outbox.dispatcher.lease-duration` | `2m` | Duration of a message claim lease |

Retry attempt count and durations must be positive. Dispatcher batch size and lease duration must also be positive.

These are application configuration properties, not environment variables documented by the current YAML configuration. Do not assume that similarly named environment variables change them.

## 4. Example Configuration

The following PowerShell example configures Resend but deliberately leaves automatic scheduling disabled:

```powershell
$env:AFFILIATEOS_EMAIL_PROVIDER_TYPE = "resend"
$env:AFFILIATEOS_RESEND_ENABLED = "true"
$env:AFFILIATEOS_RESEND_API_KEY = "<your-resend-api-key>"
$env:AFFILIATEOS_RESEND_FROM = "AffiliateOS <noreply@your-verified-domain.example>"
$env:AFFILIATEOS_RESEND_CONNECT_TIMEOUT = "3s"
$env:AFFILIATEOS_RESEND_REQUEST_TIMEOUT = "10s"

$env:AFFILIATEOS_EMAIL_OUTBOX_SCHEDULER_ENABLED = "false"
```

This selects the Resend provider but does not automatically process the outbox.

To enable automatic outbox scheduling, explicitly configure:

```powershell
$env:AFFILIATEOS_EMAIL_OUTBOX_SCHEDULER_ENABLED = "true"
$env:AFFILIATEOS_EMAIL_OUTBOX_SCHEDULER_FIXED_DELAY = "5s"
```

Do not enable automatic production delivery until the provider credentials, sender identity, verification URL, encryption key, rate-limit HMAC key, database, and operational monitoring have been verified.

The example domain and credentials above are placeholders. Replace them only with deployment-specific values.

All non-secret environment variables must be configured before the Spring Boot application starts. In production, sensitive values must be delivered through the Config Tree files documented above.

Do not put real credentials or cryptographic keys in source code, YAML files, documentation, committed shell scripts, or test fixtures containing production credentials.

Use the deployment platform's secret manager or another approved secure secret-injection mechanism.

Do not use the generic RESEND_API_KEY variable. AffiliateOS reads AFFILIATEOS_RESEND_API_KEY.

## 5. Returning to Mock Mode

To return to the default non-delivering provider and disable automatic scheduling:

```powershell
$env:AFFILIATEOS_EMAIL_PROVIDER_TYPE = "mock"
$env:AFFILIATEOS_RESEND_ENABLED = "false"
$env:AFFILIATEOS_EMAIL_OUTBOX_SCHEDULER_ENABLED = "false"
```

Restart the application for configuration changes to take effect.

Mock mode does not confirm that an email has been delivered.

The scheduler may be enabled independently while using Mock mode, but doing so still does not send real email.

## 6. Outbox Delivery Behavior

Provider selection and outbox processing are separate responsibilities.

EmailOutboxDispatcher.dispatchOnce() processes a batch of available outbox messages.

The optional EmailOutboxScheduler periodically invokes this dispatcher. It is registered only when:

AFFILIATEOS_EMAIL_OUTBOX_SCHEDULER_ENABLED=true

When scheduling is disabled, the scheduler does not automatically invoke the dispatcher. An explicitly arranged operational integration may invoke the dispatcher separately.

The dispatcher:

1. Claims available messages through a transactional service.
2. Registers delivery attempts through a separate transactional service.
3. Processes payloads and calls the email provider outside database transactions.
4. Records successful, failed, or retry-scheduled delivery transitions.

Delivery follows at-least-once semantics, not exactly-once semantics.

If a provider accepts a message but the application crashes before recording the successful state, a later retry may send the same message again. Duplicate delivery is therefore possible.

Transient provider failures can be scheduled for retry according to the configured retry policy. Permanent failures are recorded as failed messages.

Multiple application instances coordinate outbox claims through the database claim mechanism. Do not treat the scheduler as an exactly-once delivery guarantee.

## 7. Security and Operational Notes

Never log or expose the Resend API key.

Do not log verification tokens, complete email contents, raw provider response bodies, or unfiltered provider exceptions.

Use HTTPS for production provider communication.

Keep API credentials and cryptographic keys in a secret manager or secure deployment configuration.

Restrict access to production environment variables and deployment secrets.

Protect the frontend verification page and avoid exposing verification tokens through analytics, logs, or third-party scripts.

Verify the provider, scheduler, retry behavior, and monitoring independently before enabling production delivery.

Enabling the scheduler can cause it to begin processing pending outbox messages shortly after startup. Review pending messages before enabling it in production.

## 8. Configuration Tests

The backend includes configuration tests that verify provider configuration, environment-variable binding, and invalid configuration handling.

Tests use dummy credentials and do not intentionally send real email.

The integration tests use a disposable PostgreSQL Testcontainers database. They do not authorize enabling the production email provider or scheduler.
