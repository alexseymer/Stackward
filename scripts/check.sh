#!/usr/bin/env bash
# ~/.stackward/check.sh — host anomaly detection for Stackward
# stackward-check-version: 4
#
# Bump the version above whenever this file changes: the app compares it with the
# `version` this script reports and re-installs the bundled copy when it is newer.
#
# Queries system state (logs, disk, memory, services, security) and returns
# structured JSON: detected issues (each with a text-only `advice`) and a
# `coverage` object saying which data sources could actually be read.
# Read-only: it never changes anything on the host and suggests nothing to run.
#
# Installed by: scripts/bootstrap_linux.sh today; the app's onboarding should install it (PRD D2).
# Called by: Stackward Android app via SSH, on demand only (no scheduled runs).

set -uo pipefail

CHECK_VERSION=$(sed -n 's/^# stackward-check-version: *//p' "$0" 2>/dev/null | head -1)
CHECK_VERSION=${CHECK_VERSION//[!0-9]/}
CHECK_VERSION=${CHECK_VERSION//$'\r'/}
: "${CHECK_VERSION:=0}"

: "${SYSTEMD_JOURNAL_LINES:=100}"
: "${DOCKER_LOG_LINES:=50}"
: "${DISK_WARNING_PCT:=85}"
: "${DISK_CRITICAL_PCT:=95}"
: "${MEM_WARNING_PCT:=80}"
: "${PROC_MEMINFO:=/proc/meminfo}"   # overridable for tests
: "${SSHD_CONFIG:=/etc/ssh/sshd_config}"  # overridable for tests
: "${OS_RELEASE:=/etc/os-release}"
: "${PROC_UPTIME:=/proc/uptime}"
: "${REBOOT_REQUIRED_FILE:=/var/run/reboot-required}"

# Populated by gather_system_facts() for JSON output and system issues.
SYS_OS=""
SYS_KERNEL=""
SYS_UPTIME_SEC=""
SYS_REBOOT=false
SYS_UPD_TOTAL=0
SYS_UPD_SECURITY=0
SYS_UPDATES_COV=absent

# Escapes a string for use inside a JSON string literal: backslash, quote, and
# control characters (tab, CR) that would otherwise corrupt the document.
json_escape() {
    local v=$1
    v=${v//\\/\\\\}
    v=${v//\"/\\\"}
    v=${v//$'\t'/\\t}
    v=${v//$'\r'/\\r}
    printf '%s' "$v"
}

# Core detection functions
detect_disk_issues() {
    # -P: one line per filesystem, stable columns. Pseudo/read-only filesystems (snap
    # squashfs loops are always 100% full) are excluded. Mount points may contain
    # spaces, so the mount is everything after the 5th column.
    df -P -x squashfs -x tmpfs -x devtmpfs -x overlay -x iso9660 2>/dev/null | grep -E '^/' | grep -v '^/dev/loop' | sort -u | while IFS= read -r line; do
        local usage_pct mount
        usage_pct=$(echo "$line" | awk '{print $5}' | sed 's/%//')
        mount=$(echo "$line" | awk '{ $1=$2=$3=$4=$5=""; sub(/^ +/, ""); print }')
        [[ $usage_pct =~ ^[0-9]+$ ]] || continue
        mount=$(json_escape "$mount")

        if [[ $usage_pct -gt $DISK_CRITICAL_PCT ]]; then
            echo "  { \"type\": \"disk\", \"severity\": \"critical\", \"message\": \"$mount at ${usage_pct}% capacity\", \"advice\": \"Find large files with: du -xh / | sort -h | tail\" }"
        elif [[ $usage_pct -gt $DISK_WARNING_PCT ]]; then
            echo "  { \"type\": \"disk\", \"severity\": \"high\", \"message\": \"$mount at ${usage_pct}%\", \"advice\": \"Find large files with: du -xh / | sort -h | tail\" }"
        fi
    done || true
}

detect_memory_issues() {
    if [[ -f "${PROC_MEMINFO}" ]]; then
        local memtotal memavail mem_used_pct
        memtotal=$(grep MemTotal "${PROC_MEMINFO}" | awk '{print $2}')
        memavail=$(grep MemAvailable "${PROC_MEMINFO}" | awk '{print $2}')
        mem_used_pct=$(( (memtotal - memavail) * 100 / memtotal ))

        if [[ $mem_used_pct -gt $MEM_WARNING_PCT ]]; then
            echo "  { \"type\": \"memory\", \"severity\": \"high\", \"message\": \"Memory usage at ${mem_used_pct}%\", \"advice\": \"See top memory users with: ps aux --sort=-rss | head\" }"
        fi
    fi
}

detect_service_issues() {
    if command -v systemctl &>/dev/null; then
        # --no-legend drops the header and the "N loaded units listed." footer;
        # also require a unit-looking name (contains a dot) in case a systemd
        # version prints them anyway, so the footer's "0" is never read as a unit.
        systemctl list-units --state=failed --no-pager --plain --no-legend 2>/dev/null | while IFS= read -r line; do
            local unit
            unit=$(echo "$line" | awk '{print $1}')
            [[ $unit == *.* ]] || continue
            unit=$(json_escape "$unit")
            echo "  { \"type\": \"service\", \"severity\": \"critical\", \"message\": \"Unit $unit failed\", \"advice\": \"Inspect with: systemctl status $unit; journalctl -u $unit -n 50\" }"
        done || true
    fi
}

detect_security_issues() {
    # SSH password auth check
    if [[ -f "${SSHD_CONFIG}" ]]; then
        if grep -qE '^\s*PasswordAuthentication\s+yes' "${SSHD_CONFIG}" 2>/dev/null; then
            echo "  { \"type\": \"security\", \"severity\": \"critical\", \"message\": \"SSH password authentication enabled\", \"advice\": \"Set PasswordAuthentication no in sshd_config once key login works, then reload sshd (manual, as an admin).\" }"
        fi
    fi

    # Check for excessive open ports
    if command -v ss &>/dev/null; then
        local port_count
        port_count=$(ss -tlnp 2>/dev/null | grep -c LISTEN || echo "0")
        if [[ $port_count -gt 20 ]]; then
            echo "  { \"type\": \"security\", \"severity\": \"medium\", \"message\": \"High number of open listening ports ($port_count)\", \"advice\": \"List them with: ss -tlnp\" }"
        fi
    fi
}

detect_log_errors() {
    # Systemd journal errors
    if command -v journalctl &>/dev/null; then
        local error_count
        error_count=$(journalctl -n "$SYSTEMD_JOURNAL_LINES" --priority=err --no-pager 2>/dev/null | wc -l || echo "0")
        if [[ $error_count -gt 5 ]]; then
            echo "  { \"type\": \"logs\", \"severity\": \"medium\", \"message\": \"Multiple journal errors in last $SYSTEMD_JOURNAL_LINES entries\", \"advice\": \"Read them with: journalctl -p err -n 100 --no-pager\" }"
        fi
    fi

    # Docker container errors
    if command -v docker &>/dev/null; then
        local failing_containers
        failing_containers=$(docker ps --filter "status=exited" --format "{{.Names}} {{.Status}}" 2>/dev/null | grep -v "Exited (0)" || true)
        if [[ -n $failing_containers ]]; then
            local count
            count=$(echo "$failing_containers" | wc -l)
            echo "  { \"type\": \"docker\", \"severity\": \"medium\", \"message\": \"$count container(s) exited\", \"advice\": \"List them with: docker ps -a --filter status=exited\" }"
        fi
    fi
}

gather_system_facts() {
    SYS_OS=""
    SYS_KERNEL=""
    SYS_UPTIME_SEC=""
    SYS_REBOOT=false
    SYS_UPD_TOTAL=0
    SYS_UPD_SECURITY=0
    SYS_UPDATES_COV=absent

    if [[ -f "${OS_RELEASE}" ]]; then
        # shellcheck disable=SC1090
        source "${OS_RELEASE}"
        SYS_OS="${PRETTY_NAME:-${NAME:-}}"
        if [[ -n "${VERSION_ID:-}" && -n "${SYS_OS}" && "${SYS_OS}" != *"${VERSION_ID}"* ]]; then
            SYS_OS="${SYS_OS} ${VERSION_ID}"
        fi
    fi
    SYS_KERNEL=$(uname -r 2>/dev/null || true)

    if [[ -f "${PROC_UPTIME}" ]]; then
        local up
        up=$(awk '{print int($1)}' "${PROC_UPTIME}" 2>/dev/null || true)
        [[ -n "${up}" ]] && SYS_UPTIME_SEC="${up}"
    fi

    [[ -f "${REBOOT_REQUIRED_FILE}" ]] && SYS_REBOOT=true

    if command -v apt-get &>/dev/null; then
        local sim
        if sim=$(apt-get -s upgrade 2>/dev/null); then
            SYS_UPDATES_COV=ok
            # grep -c exits 1 when the count is 0 but still prints "0"; never use "|| echo 0" here
            # or command substitution captures "0" twice and JSON gets invalid "00".
            SYS_UPD_TOTAL=$(printf '%s\n' "${sim}" | grep -E '^Inst' 2>/dev/null | wc -l | tr -d '[:space:]')
            SYS_UPD_SECURITY=$(printf '%s\n' "${sim}" | grep -Ei '^Inst.*security' 2>/dev/null | wc -l | tr -d '[:space:]')
            SYS_UPD_TOTAL=$((10#${SYS_UPD_TOTAL:-0}))
            SYS_UPD_SECURITY=$((10#${SYS_UPD_SECURITY:-0}))
        else
            SYS_UPDATES_COV=denied
        fi
    fi
}

detect_system_issues() {
    if [[ "${SYS_REBOOT}" == true ]]; then
        echo "  { \"type\": \"system\", \"severity\": \"high\", \"message\": \"Reboot required\", \"advice\": \"Reboot when you can; kernel or libc updates often need it.\" }"
    fi
    if [[ "${SYS_UPDATES_COV}" == ok && "${SYS_UPD_SECURITY}" -gt 0 ]]; then
        echo "  { \"type\": \"system\", \"severity\": \"medium\", \"message\": \"${SYS_UPD_SECURITY} security update(s) pending\", \"advice\": \"Install updates on the host when ready (manual; Stackward does not run apt).\" }"
    fi
}

print_system_json() {
    echo "  \"system\": {"
    printf '    "os": "%s",\n' "$(json_escape "${SYS_OS}")"
    printf '    "kernel": "%s",\n' "$(json_escape "${SYS_KERNEL}")"
    if [[ -n "${SYS_UPTIME_SEC}" ]]; then
        printf '    "uptime_seconds": %s,\n' "${SYS_UPTIME_SEC}"
    fi
    printf '    "reboot_required": %s' "$([ "${SYS_REBOOT}" = true ] && echo true || echo false)"
    if [[ "${SYS_UPDATES_COV}" == ok ]]; then
        printf ',\n    "updates_total": %s,\n' "${SYS_UPD_TOTAL}"
        printf '    "updates_security": %s\n' "${SYS_UPD_SECURITY}"
    else
        printf '\n'
    fi
    echo "  },"
}

# Reports which data sources could actually be read, so a check that was blind
# says so instead of looking like "no issues". Values: ok | denied | absent.
detect_coverage() {
    local journal docker systemd out updates
    updates="${SYS_UPDATES_COV}"
    if ! command -v journalctl &>/dev/null; then
        journal=absent
    else
        out=$(journalctl -n 1 --no-pager 2>&1) && journal=ok || journal=denied
        [[ $out == *"No journal files"* || $out == *"insufficient permissions"* ]] && journal=denied
    fi
    if ! command -v docker &>/dev/null; then
        docker=absent
    else
        docker ps >/dev/null 2>&1 && docker=ok || docker=denied
    fi
    if ! command -v systemctl &>/dev/null; then
        systemd=absent
    else
        systemctl list-units --no-pager --plain --no-legend >/dev/null 2>&1 && systemd=ok || systemd=denied
    fi
    echo "  \"coverage\": { \"journal\": \"$journal\", \"docker\": \"$docker\", \"systemd\": \"$systemd\", \"updates\": \"$updates\" }"
}

# Main
main() {
    local timestamp hostname
    gather_system_facts
    timestamp=$(date -u +"%Y-%m-%dT%H:%M:%SZ")
    hostname=$(hostname -f 2>/dev/null || hostname)
    hostname=$(json_escape "$hostname")

    {
        echo "{"
        echo "  \"version\": $CHECK_VERSION,"
        echo "  \"timestamp\": \"$timestamp\","
        echo "  \"hostname\": \"$hostname\","
        echo "  \"issues\": ["

        # Collect all issues and join with commas
        {
            detect_disk_issues
            detect_memory_issues
            detect_service_issues
            detect_security_issues
            detect_log_errors
            detect_system_issues
        } | sed '$!s/$/,/'

        echo "  ],"
        print_system_json
        detect_coverage
        echo "}"
    }
}

main "$@"
