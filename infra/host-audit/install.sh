#!/usr/bin/env bash
set -Eeuo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"

RULE_SOURCE="${SCRIPT_DIR}/rules/affiliateos.rules"
VERIFY_SOURCE="${SCRIPT_DIR}/verify.sh"
EVENT_SOURCE="${SCRIPT_DIR}/../deployment-audit/record-event.sh"
LOGROTATE_SOURCE="${SCRIPT_DIR}/../deployment-audit/affiliateos-deployment-logrotate"

RULE_DIR="/etc/audit/rules.d"
RULE_DEST="${RULE_DIR}/affiliateos.rules"
RECORDER_DEST="/usr/local/sbin/affiliateos-record-event"
LOGROTATE_DEST="/etc/logrotate.d/affiliateos-deployment"

LOG_BASE="/var/log/affiliateos"
LOG_DIR="${LOG_BASE}/deployment"
LOG_FILE="${LOG_DIR}/events.jsonl"
AUDIT_GROUP="affiliateos-audit"

fail() {
    echo "ERROR: $*" >&2
    exit 1
}

backup_existing() {
    local target="$1"
    local backup

    if [[ -L "$target" ]]; then
        fail "Refusing to back up a symlink: $target"
    fi

    if [[ -e "$target" ]]; then
        [[ -f "$target" ]] || fail "Existing target is not a regular file: $target"
        backup="${target}.backup.$(date -u +%Y%m%dT%H%M%S%N)"
        cp -a -- "$target" "$backup"
        echo "Backup created: $backup"
    fi
}

check_destination() {
    local target="$1"

    [[ ! -L "$target" ]] || fail "Refusing to overwrite a symlink: $target"

    if [[ -e "$target" ]]; then
        [[ -f "$target" ]] || fail "Destination is not a regular file: $target"
    fi
}

check_log_path_components() {
    python3 - <<'PY_PATH'
import os
import stat

flags = os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW | os.O_CLOEXEC
fd = os.open("/", flags)
try:
    for name in ("var", "log", "affiliateos", "deployment"):
        try:
            child = os.open(name, flags, dir_fd=fd)
        except FileNotFoundError:
            break
        os.close(fd)
        fd = child
finally:
    os.close(fd)

for path in (
    "/var/log/affiliateos",
    "/var/log/affiliateos/deployment",
    "/var/log/affiliateos/deployment/events.jsonl",
):
    try:
        info = os.lstat(path)
    except FileNotFoundError:
        continue
    if stat.S_ISLNK(info.st_mode):
        raise SystemExit(f"Refusing symlink: {path}")
    if path.endswith("events.jsonl"):
        if not stat.S_ISREG(info.st_mode):
            raise SystemExit("Event log is not a regular file.")
    elif not stat.S_ISDIR(info.st_mode):
        raise SystemExit(f"Expected directory: {path}")
PY_PATH
}

prepare_log_storage() {
    python3 - "$AUDIT_GROUP" <<'PY_STORAGE'
import grp
import os
import stat
import sys

group = grp.getgrnam(sys.argv[1])
flags = os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW | os.O_CLOEXEC
fd = os.open("/", flags)

try:
    for name in ("var", "log"):
        child = os.open(name, flags, dir_fd=fd)
        os.close(fd)
        fd = child

    for name, gid, mode in (
        ("affiliateos", 0, 0o750),
        ("deployment", group.gr_gid, 0o750),
    ):
        try:
            os.mkdir(name, mode, dir_fd=fd)
        except FileExistsError:
            pass
        child = os.open(name, flags, dir_fd=fd)
        info = os.fstat(child)
        if not stat.S_ISDIR(info.st_mode):
            os.close(child)
            raise SystemExit(f"Not a directory: {name}")
        os.fchown(child, 0, gid)
        os.fchmod(child, mode)
        os.close(fd)
        fd = child

    file_flags = (
        os.O_WRONLY | os.O_APPEND | os.O_CREAT |
        os.O_NOFOLLOW | os.O_NONBLOCK | os.O_CLOEXEC
    )
    file_fd = os.open("events.jsonl", file_flags, 0o640, dir_fd=fd)
    try:
        info = os.fstat(file_fd)
        if not stat.S_ISREG(info.st_mode):
            raise SystemExit("Event log is not a regular file.")
        if info.st_nlink != 1:
            raise SystemExit("Event log must have exactly one hard link.")
        os.fchown(file_fd, 0, group.gr_gid)
        os.fchmod(file_fd, 0o640)
    finally:
        os.close(file_fd)
finally:
    os.close(fd)
PY_STORAGE
}

check_audit_immutability() {
    local audit_status
    audit_status="$(auditctl -s)" || fail "Cannot read audit status."
    printf '%s\n' "$audit_status"
    grep -Eq '^enabled[[:space:]]+[012]([[:space:]]|$)' <<<"$audit_status" || fail "Audit status has no valid enabled field."
    if grep -Eq '^enabled[[:space:]]+2([[:space:]]|$)' <<<"$audit_status"; then
        fail "Audit rules are immutable. Stopping installation."
    fi
}

check_unsafe_rules() {
    [[ ! -L "$RULE_DIR" ]] || fail "Audit rules directory is a symlink."

    if [[ ! -d "$RULE_DIR" ]]; then
        return 0
    fi

    local default_file="$RULE_DIR/audit.rules"
    local rule_file=""
    local owner=""
    local expected_md5=""
    local actual_md5=""
    local grep_status=0
    local list_file=""
    local symlink_file=""

    list_file="$(mktemp)" || fail "Unable to create temporary audit rules list."
    symlink_file="$(mktemp)" || {
        rm -f "$list_file"
        fail "Unable to create temporary symlink list."
    }

    if ! find "$RULE_DIR" -type l -print0 > "$symlink_file"; then
        rm -f "$list_file" "$symlink_file"
        fail "Unable to inspect audit rules symlinks."
    fi

    if [[ -s "$symlink_file" ]]; then
        rm -f "$list_file" "$symlink_file"
        fail "A symlink exists inside the audit rules directory."
    fi
    rm -f "$symlink_file"

    # Reject FIFOs, devices, directories and other non-regular rule entries.
    if ! find "$RULE_DIR" -name "*.rules" ! -type f -print0 > "$symlink_file"; then
        rm -f "$list_file" "$symlink_file"
        fail "Unable to inspect audit rule file types."
    fi

    if [[ -s "$symlink_file" ]]; then
        rm -f "$list_file" "$symlink_file"
        fail "A non-regular .rules entry exists inside the audit rules directory."
    fi
    rm -f "$symlink_file"

    if ! find "$RULE_DIR" -type f -name "*.rules" -print0 > "$list_file"; then
        rm -f "$list_file"
        fail "Unable to enumerate existing audit rules."
    fi

    while IFS= read -r -d '' rule_file; do
        if grep -Eq '^[[:space:]]*-e[[:space:]]+2([[:space:]]|$)' "$rule_file"; then
            rm -f "$list_file"
            fail "Immutable directive found in audit rules: $rule_file"
        else
            grep_status=$?
            [[ "$grep_status" -eq 1 ]] || {
                rm -f "$list_file"
                fail "Unable to inspect audit rules: $rule_file"
            }
        fi

        if grep -Eq '^[[:space:]]*-D([[:space:]]|$)' "$rule_file"; then
            if [[ "$rule_file" != "$default_file" ]]; then
                rm -f "$list_file"
                fail "Delete-all directive found in non-default audit rules: $rule_file"
            fi

            owner="$(dpkg-query -S "$default_file" 2>/dev/null)" || {
                rm -f "$list_file"
                fail "Cannot verify ownership of Ubuntu default audit rules."
            }

            [[ "$owner" == "auditd: $default_file" ]] || {
                rm -f "$list_file"
                fail "Ubuntu default audit rules are not owned by auditd."
            }

            expected_md5="$(
                dpkg-query -W -f='${Conffiles}\n' auditd |
                    awk -v path="$default_file" '$1 == path {print $2}'
            )" || {
                rm -f "$list_file"
                fail "Cannot query auditd conffile metadata."
            }

            [[ "$expected_md5" =~ ^[0-9a-f]{32}$ ]] || {
                rm -f "$list_file"
                fail "Cannot verify registered audit.rules checksum."
            }

            actual_md5="$(md5sum "$default_file" | awk '{print $1}')" || {
                rm -f "$list_file"
                fail "Cannot calculate default audit.rules checksum."
            }

            [[ "$actual_md5" == "$expected_md5" ]] || {
                rm -f "$list_file"
                fail "Ubuntu default audit.rules checksum mismatch."
            }

            echo "PASS: verified Ubuntu package default -D directive"
        fi
    done < "$list_file"

    rm -f "$list_file"
    echo "PASS: all audit rules inspected; no unauthorized unsafe directives found"
}

[[ "$(id -u)" -eq 0 ]] || fail "Run this script as root."

for source in \
    "$RULE_SOURCE" \
    "$VERIFY_SOURCE" \
    "$EVENT_SOURCE" \
    "$LOGROTATE_SOURCE"
do
    [[ -f "$source" && ! -L "$source" ]] || fail "Missing or unsafe source file: $source"
done

. /etc/os-release
[[ "${ID:-}" == "ubuntu" ]] || fail "Only Ubuntu is supported."
[[ "$(dpkg --print-architecture)" == "amd64" ]] || fail "Only amd64 is supported."

echo "===== PRE-INSTALL DESTINATION CHECKS ====="
check_destination "$RULE_DEST"
check_destination "$RECORDER_DEST"
check_destination "$LOGROTATE_DEST"

echo "Checking existing log-path components."
check_log_path_components

echo
echo "===== VALIDATE AUDIT WATCH PATHS ====="
for path in \
    /etc/passwd /etc/group /etc/shadow /etc/gshadow \
    /etc/sudoers /etc/sudoers.d \
    /etc/ssh/sshd_config /etc/ssh/sshd_config.d \
    /root/.ssh \
    /etc/systemd/system /etc/cron.d /etc/crontab
do
    [[ -e "$path" ]] || fail "Required audit path does not exist: $path"
done

echo
echo "===== CHECK EXISTING AUDIT RULE FILES ====="
check_unsafe_rules

echo
echo
echo "===== PRE-APT AUDIT IMMUTABILITY CHECK ====="
if command -v auditctl >/dev/null 2>&1; then
    check_audit_immutability
else
    echo "INFO: auditctl is not installed; pre-install audit status cannot be queried."
fi

echo
echo "===== INSTALL REQUIRED PACKAGES ====="
apt-get update
DEBIAN_FRONTEND=noninteractive apt-get install -y auditd audispd-plugins logrotate

echo
echo "===== VALIDATE AUDIT CONFIGURATION DIRECTORY ====="
[[ -d /etc/audit && ! -L /etc/audit ]] \
    || fail "Audit configuration directory is missing or unsafe after package installation."

echo
echo "===== RECHECK AUDIT RULE FILES AFTER PACKAGE INSTALL ====="
check_unsafe_rules

echo
echo "===== POST-APT AUDIT IMMUTABILITY CHECK ====="
command -v auditctl >/dev/null 2>&1 || fail "auditctl unavailable after package installation."
check_audit_immutability

echo
echo "===== CREATE AUDIT GROUP ====="
if ! getent group "$AUDIT_GROUP" >/dev/null; then
    groupadd --system "$AUDIT_GROUP"
fi

echo
echo "===== PREPARE DEPLOYMENT LOG STORAGE ====="
check_log_path_components
prepare_log_storage
stat -c '%U:%G:%a %n' "$LOG_BASE" "$LOG_DIR" "$LOG_FILE"

echo
echo "===== BACK UP AND INSTALL AFFILIATEOS FILES ====="
install -d -o root -g root -m 0750 "$RULE_DIR"
install -d -o root -g root -m 0755 /usr/local/sbin
install -d -o root -g root -m 0755 /etc/logrotate.d

check_destination "$RULE_DEST"
check_destination "$RECORDER_DEST"
check_destination "$LOGROTATE_DEST"

backup_existing "$RULE_DEST"
backup_existing "$RECORDER_DEST"
backup_existing "$LOGROTATE_DEST"

install -o root -g root -m 0640 "$RULE_SOURCE" "$RULE_DEST"
install -o root -g root -m 0750 "$EVENT_SOURCE" "$RECORDER_DEST"
install -o root -g root -m 0644 "$LOGROTATE_SOURCE" "$LOGROTATE_DEST"

echo
echo "===== ENABLE AND START AUDITD ====="
systemctl enable --now auditd
systemctl is-active --quiet auditd || fail "auditd is not active."

echo
echo "===== LOAD AUDIT RULES ====="
augenrules --load

echo
echo "===== VERIFY INSTALLATION ====="
bash "$VERIFY_SOURCE"

echo
echo "===== INSTALLATION COMPLETE ====="
stat -c '%A %U:%G %n' \
    "$LOG_DIR" \
    "$LOG_FILE" \
    "$RULE_DEST" \
    "$RECORDER_DEST" \
    "$LOGROTATE_DEST"

systemctl is-active auditd
