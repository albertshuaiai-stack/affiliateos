#!/usr/bin/env bash
set -Eeuo pipefail

LOG_DIR="/var/log/affiliateos/deployment"
LOG_FILE="${LOG_DIR}/events.jsonl"
AUDIT_GROUP="affiliateos-audit"

fail() {
    echo "ERROR: $*" >&2
    exit 1
}

[[ "$(id -u)" -eq 0 ]] || fail "Run as root."
[[ $# -eq 2 ]] || fail "Usage: record-event.sh EVENT_TYPE RESULT"
getent group "$AUDIT_GROUP" >/dev/null || fail "Missing group: $AUDIT_GROUP"

export AFFILIATEOS_EVENT_TYPE="$1"
export AFFILIATEOS_RESULT="$2"

python3 - "$LOG_DIR" "$LOG_FILE" <<'PY'
import datetime
import fcntl
import grp
import json
import os
import re
import stat
import sys
import uuid

log_dir, log_file = sys.argv[1:3]

events = {
    "deployment_started", "image_validated", "backup_verified",
    "migration_started", "migration_completed", "migration_failed",
    "backend_started", "deployment_verified", "deployment_aborted",
    "rollback_started", "rollback_completed", "rollback_failed",
}
results = {"started", "success", "failure", "aborted", "skipped"}

def validate(name, value, pattern, required=False):
    if not value:
        if required:
            raise SystemExit(f"Missing required field: {name}")
        return None
    if not re.fullmatch(pattern, value):
        raise SystemExit(f"Invalid value for {name}")
    return value

event_type = os.environ.get("AFFILIATEOS_EVENT_TYPE", "")
result = os.environ.get("AFFILIATEOS_RESULT", "")

if event_type not in events:
    raise SystemExit("Unsupported event type")
if result not in results:
    raise SystemExit("Unsupported result")

operator = os.environ.get("SUDO_USER") or os.environ.get("LOGNAME") or "root"
operator = validate("operator", operator, r"[A-Za-z0-9_.@-]{1,64}", True)

patterns = {
    "deployment_id": r"[A-Za-z0-9_.-]{1,80}",
    "release_version": r"[A-Za-z0-9_.+-]{1,80}",
    "image_id": r"sha256:[a-fA-F0-9]{64}",
    "image_digest": r"sha256:[a-fA-F0-9]{64}",
    "schema_before": r"[A-Za-z0-9_.-]{1,80}",
    "schema_after": r"[A-Za-z0-9_.-]{1,80}",
    "backup_id": r"[A-Za-z0-9_.:-]{1,120}",
    "approval_ref": r"[A-Za-z0-9_.:/#-]{1,120}",
}

record = {
    "timestamp": datetime.datetime.now(datetime.timezone.utc).isoformat(),
    "event_id": str(uuid.uuid4()),
    "event_type": event_type,
    "operator": operator,
    "result": result,
}

for field, pattern in patterns.items():
    value = validate(field, os.environ.get("AFFILIATEOS_" + field.upper(), ""), pattern)
    if value is not None:
        record[field] = value

group_id = grp.getgrnam("affiliateos-audit").gr_gid

directory_flags = (
    os.O_RDONLY
    | os.O_DIRECTORY
    | os.O_NOFOLLOW
    | os.O_CLOEXEC
)

# Open each directory component without following symbolic links.
var_log_fd = os.open("/var/log", directory_flags)
affiliateos_fd = os.open(
    "affiliateos", directory_flags, dir_fd=var_log_fd
)
log_dir_fd = os.open(
    "deployment", directory_flags, dir_fd=affiliateos_fd
)

base_stat = os.fstat(affiliateos_fd)
if not stat.S_ISDIR(base_stat.st_mode) or base_stat.st_uid != 0:
    raise SystemExit("Unsafe AffiliateOS log base directory")

if stat.S_IMODE(base_stat.st_mode) & 0o022:
    raise SystemExit("AffiliateOS log base directory is writable by group or others")

dir_stat = os.fstat(log_dir_fd)
if (
    not stat.S_ISDIR(dir_stat.st_mode)
    or dir_stat.st_uid != 0
    or dir_stat.st_gid != group_id
    or stat.S_IMODE(dir_stat.st_mode) != 0o750
):
    raise SystemExit("Deployment log directory has unexpected ownership or permissions")

file_flags = (
    os.O_WRONLY
    | os.O_APPEND
    | os.O_NOFOLLOW
    | os.O_CLOEXEC
    | os.O_NONBLOCK
)

# The installer or logrotate must create the file. Never create it here.
fd = os.open("events.jsonl", file_flags, dir_fd=log_dir_fd)

file_stat = os.fstat(fd)
if (
    not stat.S_ISREG(file_stat.st_mode)
    or file_stat.st_uid != 0
    or file_stat.st_gid != group_id
    or stat.S_IMODE(file_stat.st_mode) != 0o640
):
    os.close(fd)
    raise SystemExit("Deployment event log has unexpected type, ownership or permissions")

with os.fdopen(fd, "a", encoding="utf-8") as stream:
    fcntl.flock(stream.fileno(), fcntl.LOCK_EX)
    stream.write(json.dumps(record, separators=(",", ":"), ensure_ascii=True) + "\n")
    stream.flush()
    os.fsync(stream.fileno())
    fcntl.flock(stream.fileno(), fcntl.LOCK_UN)

os.close(log_dir_fd)
os.close(affiliateos_fd)
os.close(var_log_fd)

print(f"Recorded {event_type}: {result} ({record['event_id']})")
PY
