#!/usr/bin/env bash
set -Eeuo pipefail

fail() {
    echo "FAIL: $*" >&2
    exit 1
}

pass() {
    echo "PASS: $*"
}

[[ "$(id -u)" -eq 0 ]] || fail "Run as root."

echo "===== AUDITD SERVICE ====="
systemctl is-active --quiet auditd || fail "auditd is not active."
pass "auditd active"

echo
echo "===== AUDIT SUBSYSTEM ====="
audit_status="$(auditctl -s)" || fail "Cannot read audit status."
printf '%s\n' "$audit_status"
grep -Eq '^enabled[[:space:]]+[12]([[:space:]]|$)' <<<"$audit_status" || fail "Audit subsystem is not enabled."
pass "audit subsystem enabled"

echo
echo "===== AFFILIATEOS RULES ====="
rule_file="/etc/audit/rules.d/affiliateos.rules"
[[ ! -L "$rule_file" && -f "$rule_file" ]] || fail "Missing or unsafe AffiliateOS rules file."
rule_meta="$(stat -c '%U:%G:%a' "$rule_file")"
[[ "$rule_meta" == "root:root:640" ]] || fail "Unexpected audit rules file ownership or mode."
pass "audit rules file metadata"
loaded_rules="$(auditctl -l)" || fail "Cannot list audit rules."
for key in \
    affiliateos_identity \
    affiliateos_privilege_config \
    affiliateos_ssh_config \
    affiliateos_ssh_keys \
    affiliateos_service_config \
    affiliateos_scheduler_config \
    affiliateos_audit_config
do
    grep -q -- "$key" <<<"$loaded_rules" || fail "Missing rule key: $key"
    echo "PASS: $key"
done

echo
echo "===== AUDIT GROUP AND LOG DIRECTORY ====="
getent group affiliateos-audit >/dev/null || fail "Missing audit group."
for path in /var/log/affiliateos /var/log/affiliateos/deployment; do
    [[ ! -L "$path" && -d "$path" ]] || fail "Missing, unsafe, or symlinked log directory: $path"
done
base_meta="$(stat -c '%U:%G:%a' /var/log/affiliateos)"
dir_meta="$(stat -c '%U:%G:%a' /var/log/affiliateos/deployment)"
echo "base: $base_meta"
echo "deployment: $dir_meta"
[[ "$base_meta" == "root:root:750" ]] || fail "Unexpected log base ownership or mode."
[[ "$dir_meta" == "root:affiliateos-audit:750" ]] || fail "Unexpected deployment directory ownership or mode."
pass "log directory ownership and permissions"

echo
echo "===== EVENT RECORDER ====="
recorder="/usr/local/sbin/affiliateos-record-event"
[[ ! -L "$recorder" && -f "$recorder" && -x "$recorder" ]] || fail "Event recorder missing, unsafe, or not executable."
recorder_meta="$(stat -c '%U:%G:%a' "$recorder")"
[[ "$recorder_meta" == "root:root:750" ]] || fail "Unexpected event recorder ownership or mode."
pass "event recorder metadata"

if [[ -L /var/log/affiliateos/deployment/events.jsonl ]]; then
    fail "Event log must not be a symlink."
elif [[ -e /var/log/affiliateos/deployment/events.jsonl ]]; then
    [[ -f /var/log/affiliateos/deployment/events.jsonl ]] || fail "Event log is not a regular file."
    [[ "$(stat -c '%h' /var/log/affiliateos/deployment/events.jsonl)" == "1" ]] || fail "Event log has unexpected hard links."
    file_meta="$(stat -c '%U:%G:%a' /var/log/affiliateos/deployment/events.jsonl)"
    echo "$file_meta"
    [[ "$file_meta" == "root:affiliateos-audit:640" ]] || fail "Unexpected event log ownership or mode."
    python3 -c 'import json,sys; [json.loads(line) for line in open(sys.argv[1], encoding="utf-8") if line.strip()]' /var/log/affiliateos/deployment/events.jsonl || fail "Invalid JSONL event log."
    pass "existing event log is valid JSONL"
else
    echo "INFO: event log has not been created yet."
fi

echo
echo "===== LOGROTATE CONFIGURATION ====="
logrotate_file="/etc/logrotate.d/affiliateos-deployment"
[[ ! -L "$logrotate_file" && -f "$logrotate_file" ]] || fail "Missing, unsafe, or symlinked logrotate policy."
logrotate_meta="$(stat -c '%U:%G:%a' "$logrotate_file")"
[[ "$logrotate_meta" == "root:root:644" ]] || fail "Unexpected logrotate policy ownership or mode."
state_file="$(mktemp /run/affiliateos-logrotate-check.XXXXXX)"
trap 'rm -f "$state_file"' EXIT
logrotate --debug --state "$state_file" /etc/logrotate.d/affiliateos-deployment >/dev/null 2>&1 || fail "logrotate configuration validation failed."
pass "logrotate configuration parsed"

echo
echo "===== VERIFICATION COMPLETE ====="
