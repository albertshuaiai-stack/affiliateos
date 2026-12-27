# AffiliateOS VPS Host Security Baseline

## 1. Purpose and Scope

This document defines the host-level security baseline for deploying
AffiliateOS on a self-managed Ubuntu Server 24.04 VPS.

It complements:

- `backend/docs/production-configuration.md`
- `backend/docs/production-deployment-runbook.md`
- `infra/compose.production.yaml`

This document covers host administration, SSH, firewall policy, Docker
network exposure, TLS termination, system maintenance, secrets protection,
and host recovery.

It does not replace application security controls, database backup
procedures, or the production deployment runbook.

### 1.1 Deployment Security Boundary

The intended production traffic path is:

    Internet
       |
       | TCP 80 / 443
       v
    Host reverse proxy (Caddy recommended)
       |
       | HTTP to 127.0.0.1:8080
       v
    AffiliateOS Backend container
       |
       | Private Docker network
       +------ PostgreSQL
       |
       +------ Redis

The production Compose configuration currently publishes the backend only
on `127.0.0.1:8080`.

PostgreSQL and Redis must not be published on public host interfaces.

The reverse proxy is a host-level service in this baseline. If a containerized
proxy is adopted later, its port publishing, network membership, privileges,
and secret mounts must be reviewed separately.

### 1.2 Mandatory Safety Rules

- Confirm the VPS provider console or recovery access before host changes.
- Keep an existing administrative SSH session open during SSH changes.
- Verify a second SSH session before closing the original session.
- Never enable a firewall before confirming the intended SSH allow rule.
- Never assume UFW alone blocks Docker-published ports.
- Never expose PostgreSQL, Redis, or the backend directly to the Internet.
- Never expose the Docker daemon TCP API publicly.
- Never put passwords, private keys, tokens, or production environment files
  in Git, container images, shell history, or diagnostic output.
- Do not delete Docker volumes as a troubleshooting shortcut.
- Apply host changes during an approved maintenance window.
- Record the previous configuration and recovery procedure before changes.

## 2. VPS Provisioning Baseline

### 2.1 Operating System

Recommended baseline:

- Ubuntu Server 24.04 LTS, 64-bit.
- A supported kernel and security update channel.
- Accurate system time using systemd-timesyncd or an approved time service.
- A non-root administrative account with sudo access.
- SSH key-based administrative access.

Record the following during provisioning:

- VPS provider and instance identifier.
- Operating system release and kernel version.
- Public IPv4 and IPv6 addresses, if assigned.
- SSH port and administrative account.
- Provider firewall rules.
- Recovery console access procedure.
- DNS records associated with the application.

Do not put credentials or private key material in this record.

### 2.2 Initial System Inspection

Run on the VPS:

```bash
cat /etc/os-release
uname -r
timedatectl status
ip -brief address
ip route
sudo ss -lntup
```

Review listening services before opening public firewall ports.

Do not assume that an unfamiliar listener is safe to expose.

### 2.3 System Updates

Review available updates:

```bash
sudo apt update
apt list --upgradable
```

Apply approved updates:

```bash
sudo apt upgrade
```

For production systems:

Review major kernel and runtime changes before applying them.

Schedule reboots when required.

Verify Docker, PostgreSQL, Redis, the reverse proxy, and AffiliateOS
after a reboot.

Keep a recovery path if a kernel or network update prevents SSH access.

Unattended security updates may be enabled after reviewing the VPS provider's
maintenance and reboot policy.

Inspect the current configuration before changing it:

```bash
systemctl status unattended-upgrades --no-pager
```

Do not assume automatic upgrades are enabled merely because the package
is installed.

## 3. Administrative Accounts and SSH
### 3.1 Administrative Account

Use a dedicated non-root account for routine administration.

Verify its identity and sudo capability:

```bash
id
sudo -v
sudo -l
```

Do not use the root account for routine application deployment.

Membership in the docker group effectively grants root-equivalent control
over the host. Add users to this group only when that privilege is explicitly
required and approved.

### 3.2 Verify SSH Key Access Before Hardening

Before disabling password authentication:

Confirm the intended administrative account exists.

Install its public SSH key using a trusted provisioning method.

Verify the public key fingerprint through a trusted channel.

Open a second SSH session using the key.

Confirm that the second session can run approved sudo commands.

Keep the original SSH session open.

Do not proceed if key-based access or the recovery console has not been
verified.

The private key must remain on the administrator's trusted device. Never
copy it into the repository or the VPS application directory.

### 3.3 SSH Configuration

Inspect the effective configuration and included drop-in files:

```bash
sudo sshd -t
sudo sshd -T | grep -Ei \
  '^(port|permitrootlogin|passwordauthentication|kbdinteractiveauthentication|pubkeyauthentication|allowusers)'
```

After verifying key access and recovery access, an administrator may create
a dedicated drop-in such as:

/etc/ssh/sshd_config.d/60-affiliateos-hardening.conf

Recommended settings, subject to the existing authentication policy:

```text
PermitRootLogin no
PubkeyAuthentication yes
PasswordAuthentication no
KbdInteractiveAuthentication no
```

Do not blindly overwrite existing SSH configuration.

Check whether an earlier included file or cloud-init configuration changes
the effective values. OpenSSH generally uses the first obtained value for
many directives, so file ordering matters.

Validate before reloading:

```bash
sudo sshd -t
sudo sshd -T | grep -Ei \
  '^(permitrootlogin|passwordauthentication|kbdinteractiveauthentication|pubkeyauthentication)'
```

Only after validation, reload SSH:

```bash
sudo systemctl reload ssh
```

Keep the original session open. From a separate terminal, establish a new
SSH connection and verify login and sudo access.

If the new connection fails, use the original session or provider console
to restore the previous known-good configuration, validate with sshd -t,
and reload SSH.

Do not close the original session until the new connection is confirmed.

### 3.4 SSH Exposure

Prefer restricting SSH at the VPS provider firewall to known administrative
source IP addresses.

If the administrator uses dynamic IP addresses, define an appropriate
secure access strategy before applying source restrictions. Do not guess
or hard-code an unverified management IP.

Changing the SSH port is not a substitute for key authentication, access
restriction, or patching.

## 4. Firewall Policy
### 4.1 Intended Public Inbound Policy

The default public inbound policy should be deny-by-default.

| Port | Protocol | Purpose | Exposure |
|---:|---|---|---|
| 22 | TCP | SSH administration | Restricted management sources |
| 80 | TCP | HTTP / ACME validation and redirect | Public if required |
| 443 | TCP | HTTPS application access | Public |
| 5432 | TCP | PostgreSQL | Never public |
| 6379 | TCP | Redis | Never public |
| 8080 | TCP | Backend | Loopback only |

Adjust the SSH port only if the actual server configuration uses a different
port.

IPv6 must be considered separately. If the VPS has public IPv6 connectivity,
apply equivalent provider firewall and host firewall restrictions to IPv6.

### 4.2 Provider Firewall

Prefer configuring an upstream provider firewall as an additional security
boundary.

Allow only:

SSH from approved management sources.

TCP 80 when required for HTTP redirection or certificate validation.

TCP 443 for HTTPS.

Do not allow public access to PostgreSQL, Redis, or Backend.

Verify both IPv4 and IPv6 rules. A restrictive IPv4 policy does not protect
an independently exposed IPv6 interface.

### 4.3 UFW Preparation

Inspect existing rules before changing them:

```bash
sudo ufw status verbose
sudo ufw status numbered
sudo ss -lntup
```

Before enabling UFW:

Identify the actual SSH port.

Add an allow rule for that port.

Prefer limiting SSH to approved management source addresses.

Confirm provider firewall access and recovery console availability.

Keep the current SSH session open.

Example for a server using SSH port 22:

```bash
sudo ufw allow 22/tcp
```

Where a stable management source is known, a narrower rule is preferable:

```bash
sudo ufw allow from <ADMIN_SOURCE_CIDR> to any port 22 proto tcp
```

Replace the placeholder with a verified CIDR. Do not execute the example
with the placeholder unchanged.

For a public web service:

```bash
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp
```

After reviewing the rules and confirming the SSH allow rule:

```bash
sudo ufw default deny incoming
sudo ufw default allow outgoing
sudo ufw enable
sudo ufw status verbose
```

If IPv6 is enabled, verify that UFW IPv6 handling is enabled and that
equivalent restrictions apply.

Never run these commands blindly on a remote VPS without a verified
recovery path.

### 4.4 Docker and Firewall Interaction

Docker manipulates host networking and packet-filtering rules.

Depending on the Docker networking and firewall backend, published container
ports may be reachable through paths that are not adequately restricted by
ordinary UFW rules.

Therefore:

Do not treat ufw status as proof that all container ports are private.

Bind internal application ports to 127.0.0.1 when host-only access is
intended.

Keep PostgreSQL and Redis without public port publishing.

Use the VPS provider firewall as an additional external boundary.

Review Docker's forwarding and packet-filtering rules when changing
published ports or firewall policy.

If explicit Docker forwarding restrictions are needed, implement and test
them using the active Docker firewall backend and the appropriate
forwarding chain, such as DOCKER-USER where applicable.

Do not paste generic iptables rules into production without first identifying
the active firewall backend and testing that container-to-container traffic,
loopback access, DNS, and established connections remain functional.

### 4.5 Verify Public Exposure

On the VPS:

```bash
sudo ss -lntup
docker ps --format 'table {{.Names}}\t{{.Ports}}'
```

Expected application boundary:

Backend published on 127.0.0.1:8080.

PostgreSQL has no public host port.

Redis has no public host port.

Reverse proxy listens on the intended public web interfaces.

Also test from an independent external network. A local listening-socket
inspection alone does not prove that provider firewalls, IPv6, or Docker
forwarding are correctly restricted.

## 5. Docker Host Security
### 5.1 Docker Daemon

Do not expose the Docker daemon on an unauthenticated TCP socket.

Protect /var/run/docker.sock.

Restrict membership in the docker group.

Use trusted images and controlled image updates.

Keep Docker Engine and Compose patched.

Do not mount the Docker socket into AffiliateOS application containers.

Inspect the daemon:

```bash
sudo systemctl status docker --no-pager
docker version
docker info
```

### 5.2 Container Security Expectations

The production Backend and migration containers should retain the security
controls defined in the production Compose file, including:

Non-root execution.

Read-only root filesystem where configured.

Dropped Linux capabilities.

no-new-privileges.

Explicitly mounted runtime secrets.

No unnecessary public port publishing.

Do not weaken these settings to work around an application startup problem
without reviewing the security implications.

PostgreSQL and Redis require writable persistent storage. Their storage
requirements do not justify publishing their service ports publicly.

### 5.3 Docker Network

Keep database and cache communication on the private production Docker
network.

The intended application connections are:

Backend to PostgreSQL using the Compose service name.

Backend to Redis using the Compose service name.

Host reverse proxy to Backend through loopback.

Do not add public network interfaces or external port mappings to database
and cache services for convenience.

## 6. TLS and Reverse Proxy
### 6.1 Recommended Architecture

Caddy is the recommended host-level reverse proxy for this baseline because
it supports automated certificate acquisition and renewal.

Nginx is also acceptable when certificate issuance, renewal, and TLS
configuration are managed explicitly.

The reverse proxy must forward application traffic to:

http://127.0.0.1:8080

Do not configure the reverse proxy to forward directly to a public backend
interface.

### 6.2 Prerequisites

Before enabling public HTTPS:

Register and control the intended application domain.

Configure the DNS A record to the VPS IPv4 address.

Configure the AAAA record only when IPv6 is correctly routed and protected.

Allow required inbound ports at the provider firewall and host firewall.

Verify that no conflicting service owns ports 80 or 443.

Confirm that the backend is reachable on loopback.

Do not publish an AAAA record that points to an unconfigured or unprotected
IPv6 interface.

### 6.3 Reverse Proxy Requirements

The proxy configuration must:

Accept public HTTPS connections for the approved hostname.

Forward requests to 127.0.0.1:8080.

Preserve the original Host header.

Forward the client protocol and client address using trusted proxy headers.

Avoid trusting arbitrary client-supplied forwarding headers.

Redirect HTTP to HTTPS where appropriate.

Keep certificate private keys outside Git and application images.

Support certificate renewal and renewal monitoring.

Only trust forwarded headers from the reverse proxy or another explicitly
trusted network boundary.

### 6.4 TLS Validation

After configuring the reverse proxy:

```bash
curl -I https://<APPLICATION_DOMAIN>
```

Replace the placeholder with the actual approved domain.

Verify:

The certificate is valid for the hostname.

The certificate chain is trusted.

HTTP redirects to HTTPS if configured.

The application responds through the proxy.

Certificate renewal is operational.

Do not enable HSTS until HTTPS works reliably for the intended domain and
all required subdomains have been evaluated.

HSTS can make browser access difficult to recover if HTTPS is misconfigured.

### 6.5 Application Health Endpoint

The Compose healthcheck checks the Backend's local Actuator endpoint.

That container healthcheck is not a replacement for external HTTPS checks.

Verify both:

Container health through Docker.

Public application reachability through the reverse proxy.

Keep detailed Actuator endpoints restricted according to the application's
production security configuration.

## 7. Host Secrets and File Permissions
### 7.1 Secret Storage

Production secrets must be stored outside the Git working tree and outside
container image build contexts.

Use dedicated host-side directories for:

Production application configuration.

PostgreSQL bootstrap and application credentials.

Redis ACL configuration.

JWT private and public keys.

Migration credentials.

Encryption and provider credentials where applicable.

Follow production-configuration.md as the source of truth for exact
secret paths and required ownership.

### 7.2 Permissions

Use the minimum permissions needed by the host deployment identity and
the container process that reads each mounted secret.

Inspect metadata without printing secret contents:

```bash
sudo stat -c '%A %U:%G %n' <SECRET_FILE_PATH>
sudo namei -l <SECRET_FILE_PATH>
```

Replace the placeholder with a specific file path.

Do not use broad permissions such as chmod -R 777.

Do not print private key contents, passwords, ACL files, or production
environment files in diagnostic output.

### 7.3 Backups

Back up required secrets and configuration using an approved encrypted
backup mechanism.

A database backup without the corresponding recovery-critical secrets
may not be sufficient to restore the application.

Protect backup access separately from routine deployment access.

## 8. System Services, Logs, and Monitoring
### 8.1 Service Status

Inspect relevant services:

```bash
systemctl --failed
systemctl status docker --no-pager
systemctl status ssh --no-pager
```

Include the reverse proxy service when installed.

### 8.2 Logs

Review system logs:

```bash
journalctl -p warning -b --no-pager
journalctl -u docker --since "24 hours ago" --no-pager
journalctl -u ssh --since "24 hours ago" --no-pager
```

Review reverse proxy logs using its configured logging destination.

Do not place passwords, private keys, access tokens, or secret environment
values in logs.

Define log retention and disk usage limits. Ensure that log rotation does
not remove evidence required for incident investigation.

### 8.2.1 AffiliateOS Audit Records

AffiliateOS uses two separate local audit sources. They serve different
purposes and must not be treated as interchangeable.

**Host auditd records**

The auditd rules monitor security-sensitive host configuration changes:

- `affiliateos_identity`: `/etc/passwd`, `/etc/group`, `/etc/shadow`,
  and `/etc/gshadow`.
- `affiliateos_privilege_config`: `/etc/sudoers` and `/etc/sudoers.d`.
- `affiliateos_ssh_config`: SSH server configuration files.
- `affiliateos_ssh_keys`: `/root/.ssh`.
- `affiliateos_service_config`: `/etc/systemd/system`.
- `affiliateos_scheduler_config`: `/etc/cron.d` and `/etc/crontab`.
- `affiliateos_audit_config`: `/etc/audit`.

Check auditd service state, kernel audit status, and loaded rules:

```bash
systemctl is-active auditd
auditctl -s
auditctl -l
```

Search recent events by rule key, for example:

```bash
ausearch -k affiliateos_identity -ts recent
ausearch -k affiliateos_privilege_config -ts recent
ausearch -k affiliateos_ssh_config -ts recent
```

The audit log location is determined by `log_file` in
`/etc/audit/auditd.conf`. Ubuntu commonly uses
`/var/log/audit/audit.log`; verify the actual setting before reviewing
or configuring log storage:

```bash
grep -E '^[[:space:]]*log_file[[:space:]]*=' /etc/audit/auditd.conf
```

Auditd log rotation and retention are governed by the host's auditd
configuration and applicable system log-rotation policy. Review
`/etc/audit/auditd.conf` and the active rotation configuration.
Do not assume a fixed retention period without verifying those settings.

**Deployment JSONL records**

The deployment recorder records release-level operational milestones,
including image validation, backup verification, migration outcomes,
Backend startup, final verification, and rollback outcomes.

Its log is:

`/var/log/affiliateos/deployment/events.jsonl`

The recorder is installed at:

`/usr/local/sbin/affiliateos-record-event`

Its repository source and installation procedure are maintained under
`infra/deployment-audit/` and `infra/host-audit/`.

The deployment JSONL log has a dedicated log-rotation policy at
`/etc/logrotate.d/affiliateos-deployment`: daily rotation, an additional
20 MB size threshold, up to 90 rotated files, compression with delayed
compression, and replacement files owned by `root:affiliateos-audit`
with mode `0640`. Ninety rotated files is a file-count limit, not a
guaranteed 90-day retention period.

**Evidence boundaries**

Both sources are stored locally on the VPS. Privileged root access can
alter or remove local evidence. Neither source is a tamper-proof remote
archive or an approval mechanism.

Protect evidence required for incident investigation through separately
controlled backups and access restrictions. Never place passwords,
private keys, access tokens, or secret environment values in logs.

### 8.3 Disk and Resource Monitoring

Monitor:

```bash
df -h
df -i
free -h
docker system df
```

Alert on:

Low filesystem capacity.

Low inode availability.

Unexpected container restarts.

PostgreSQL or Redis health failures.

Certificate renewal failures.

Repeated SSH authentication failures.

Unexpected public listeners.

Backup failures.

Do not use broad Docker prune commands as routine disk maintenance.
Review image, container, and volume ownership before removing anything.

## 9. Reboot and Recovery Readiness

Before a planned reboot:

Confirm recent database backups and their verification records.

Confirm access to the VPS provider recovery console.

Record current container and service status.

Confirm Docker restart policies.

Confirm the reverse proxy is enabled at boot.

Confirm required secret files are mounted from persistent host paths.

Ensure no required runtime secret exists only in a temporary directory.

After reboot:

```bash
systemctl --failed
systemctl status docker --no-pager
docker ps
sudo ss -lntup
```

Then verify:

PostgreSQL and Redis are healthy.

Backend is healthy.

The backend remains bound to loopback.

The reverse proxy is active.

Public HTTPS works.

Certificate validity is correct.

Backups and monitoring remain operational.

### 9.1 SSH Lockout Recovery

If SSH access fails:

Use the VPS provider's out-of-band console.

Inspect the SSH service and recent logs.

Check the effective SSH configuration.

Validate configuration with sshd -t.

Restore the last known-good configuration if required.

Reload SSH and test a new connection.

Do not disable all firewall rules or expose SSH to unrestricted public access
as an unreviewed emergency shortcut.

### 9.2 Network Lockout Recovery

If firewall changes block access:

Use the provider console.

Inspect UFW and provider firewall rules.

Identify the actual SSH port and intended management source.

Restore a narrowly scoped administrative allow rule.

Verify SSH from a separate connection.

Reapply the intended firewall policy only after connectivity is proven.

### 9.3 Suspected Host Compromise

For suspected host compromise:

Restrict affected access using the provider control plane.

Preserve logs and relevant forensic evidence.

Rotate credentials from a trusted environment.

Review SSH keys, sudo access, Docker access, and exposed services.

Assess whether host rebuild is safer than in-place cleanup.

Restore application data only through the approved recovery procedure.

Do not assume that restarting containers removes a host-level compromise.

## 10. Production Host Acceptance Checklist

Complete and record this checklist before directing production traffic
to the VPS.

Ubuntu release and kernel are supported.
Administrative non-root account and sudo access verified.
SSH key login verified in a separate session.
Root SSH login disabled after recovery access was verified.
Password-based SSH authentication disabled after key verification.
Provider firewall rules reviewed for IPv4 and IPv6.
Host firewall rules reviewed and SSH access verified.
Docker daemon is not publicly exposed.
Docker-published ports reviewed independently of UFW.
PostgreSQL and Redis are not publicly reachable.
Backend is bound only to 127.0.0.1:8080.
Reverse proxy forwards only to the loopback backend.
Public HTTPS certificate and renewal verified.
Host secrets are outside Git and image build contexts.
Secret file ownership and permissions reviewed.
System updates and reboot policy established.
Logs, disk usage, and service health monitoring established.
Database backup and recovery procedure verified.
VPS provider console recovery access tested or confirmed.

Record the verification date, operator, VPS identifier, application domain,
and any approved exceptions.

Do not mark the host production-ready while a critical item remains
unverified.

## 11. Related Documents

../../backend/docs/production-configuration.md

../../backend/docs/production-deployment-runbook.md

../compose.production.yaml

This document is a security baseline and operational guide. Actual host
configuration must be inspected and verified on the target VPS before
production traffic is enabled.
