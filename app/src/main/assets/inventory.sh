#!/usr/bin/env bash
# ~/.stackward/inventory.sh — host software inventory for Stackward
# stackward-inventory-version: 1
#
# Bump the version above whenever this file changes: the app compares it with the
# `version` this script reports and re-installs the bundled copy when it is newer.
#
# Lists installed packages (dpkg, rpm, or apk) plus OS and kernel identity and
# returns one JSON document. `coverage` says which sources could actually be
# read. Read-only: it never writes anything on the host, never uses sudo, and
# needs only bash, coreutils, sed, awk, and the host's own package tool.
#
# Installed by: the app's onboarding, same refresh rule as check.sh (PRD D2, §5.5).
# Called by: Stackward Android app via SSH, on demand only (no scheduled runs).

set -uo pipefail

INVENTORY_VERSION=$(sed -n 's/^# stackward-inventory-version: *//p' "$0" 2>/dev/null | head -1)
INVENTORY_VERSION=${INVENTORY_VERSION//[!0-9]/}
: "${INVENTORY_VERSION:=0}"

: "${OS_RELEASE:=/etc/os-release}"
: "${OS_RELEASE_FALLBACK:=/usr/lib/os-release}"
: "${PROC_VERSION:=/proc/version}"
: "${APK_DB:=/lib/apk/db/installed}"
: "${DPKG_QUERY:=dpkg-query}"
: "${RPM:=rpm}"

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

# True when $1 names an executable: a path if it contains a slash, otherwise a
# command looked up on PATH. Lets tests point DPKG_QUERY / RPM at fixture scripts.
cmd_present() {
    local c=$1
    [[ -n $c ]] || return 1
    if [[ $c == */* ]]; then
        [[ -x "$c" && ! -d "$c" ]]
    else
        command -v "$c" >/dev/null 2>&1
    fi
}

# Reads ID, VERSION_ID, VERSION_CODENAME, ID_LIKE from an os-release file.
# Missing keys stay empty. Values may be quoted with " or '.
parse_os_release() {
    local file=$1 line key val
    OS_ID=""
    OS_VERSION_ID=""
    OS_CODENAME=""
    OS_ID_LIKE=""
    while IFS= read -r line || [[ -n $line ]]; do
        line=${line%$'\r'}
        [[ $line =~ ^[[:space:]]*# ]] && continue
        [[ $line == *=* ]] || continue
        key=${line%%=*}
        val=${line#*=}
        key=${key//[[:space:]]/}
        if [[ $val == \"*\" ]]; then
            val=${val#\"}
            val=${val%\"}
        elif [[ $val == \'*\' ]]; then
            val=${val#\'}
            val=${val%\'}
        fi
        case $key in
            ID) OS_ID=$val ;;
            VERSION_ID) OS_VERSION_ID=$val ;;
            VERSION_CODENAME) OS_CODENAME=$val ;;
            ID_LIKE) OS_ID_LIKE=$val ;;
        esac
    done < "$file"
}

# Kernel package version from /proc/version. Debian kernels end with
# "Debian 6.1.119-1 (date)"; Ubuntu may carry "Ubuntu 6.8.0-49.49-generic".
# Compiler banners also contain "Debian …" / "Ubuntu …", so those are skipped.
parse_kernel_package_version() {
    local line="" token="" last=""
    KERNEL_PACKAGE_VERSION=""
    [[ -r "${PROC_VERSION}" ]] || return 0
    IFS= read -r line < "${PROC_VERSION}" || true
    line=${line%$'\r'}

    # Ubuntu: take the last "Ubuntu <ver>" whose version looks like a kernel
    # package (contains a hyphen, no "ubuntu" in the token — gcc packages do).
    last=""
    while [[ $line =~ Ubuntu\ ([^[:space:]]+) ]]; do
        token=${BASH_REMATCH[1]}
        if [[ $token == *-* && ${token,,} != *ubuntu* ]]; then
            last=$token
        fi
        line=${line#*Ubuntu "${token}"}
    done
    if [[ -n $last ]]; then
        KERNEL_PACKAGE_VERSION=$last
        return 0
    fi

    # Debian: "Debian <ver> (" after the compiler banner, not "Debian <ver>)".
    line=""
    IFS= read -r line < "${PROC_VERSION}" || true
    last=""
    while [[ $line =~ Debian\ ([0-9][^[:space:]]*)\ \( ]]; do
        last=${BASH_REMATCH[1]}
        line=${line#*Debian "${last}"}
    done
    KERNEL_PACKAGE_VERSION=$last
}

# Shared awk helpers: JSON-escape every string, then emit one package object.
# Package arrays are built in a single awk pass (no per-package subprocess).
AWK_JSON_ESCAPE='
function json_escape(s,    out, i, c, n, j, code) {
    out = ""
    n = length(s)
    for (i = 1; i <= n; i++) {
        c = substr(s, i, 1)
        if (c == "\\") { out = out "\\\\"; continue }
        if (c == "\"") { out = out "\\\""; continue }
        code = 0
        if (c < " ") {
            for (j = 1; j < 32; j++) {
                if (c == sprintf("%c", j)) { code = j; break }
            }
        }
        if (code == 9) out = out "\\t"
        else if (code == 10) out = out "\\n"
        else if (code == 13) out = out "\\r"
        else if (code > 0) out = out sprintf("\\u%04x", code)
        else out = out c
    }
    return out
}
function emit_pkg(name, version, source, source_version, arch) {
    if (pkg_count > 0) printf ","
    pkg_count++
    printf "{\"name\":\"%s\",\"version\":\"%s\",\"source\":\"%s\",\"source_version\":\"%s\",\"arch\":\"%s\"}",
        json_escape(name), json_escape(version), json_escape(source),
        json_escape(source_version), json_escape(arch)
}
'

collect_dpkg_packages() {
    # Format fields are dpkg-query variables, not shell expansions.
    # shellcheck disable=SC2016
    "$DPKG_QUERY" -W -f '${Package}\t${Version}\t${source:Package}\t${source:Version}\t${Architecture}\t${db:Status-Abbrev}\n' 2>/dev/null |
        awk -F '\t' "${AWK_JSON_ESCAPE}"'
        BEGIN { pkg_count = 0; printf "[" }
        {
            status = $6
            if (status !~ /^(ii|hi)/) next
            name = $1
            version = $2
            source = $3
            source_version = $4
            arch = $5
            if (source == "") source = name
            if (source_version == "") source_version = version
            emit_pkg(name, version, source, source_version, arch)
        }
        END { printf "]" }
        '
}

collect_rpm_packages() {
    "$RPM" -qa --qf '%{NAME}\t%{EPOCH}\t%{VERSION}-%{RELEASE}\t%{SOURCERPM}\t%{ARCH}\n' 2>/dev/null |
        awk -F '\t' "${AWK_JSON_ESCAPE}"'
        BEGIN { pkg_count = 0; printf "[" }
        {
            name = $1
            epoch = $2
            vr = $3
            sourcerpm = $4
            arch = $5
            if (name == "") next
            if (epoch == "" || epoch == "(none)") version = vr
            else version = epoch ":" vr
            source = name
            if (sourcerpm != "" && sourcerpm != "(none)") {
                suffix = "-" vr ".src.rpm"
                slen = length(suffix)
                if (length(sourcerpm) > slen && substr(sourcerpm, length(sourcerpm) - slen + 1) == suffix)
                    source = substr(sourcerpm, 1, length(sourcerpm) - slen)
            }
            emit_pkg(name, version, source, version, arch)
        }
        END { printf "]" }
        '
}

collect_apk_packages() {
    awk "${AWK_JSON_ESCAPE}"'
    function trim(s) {
        sub(/^[[:space:]]+/, "", s)
        sub(/[[:space:]]+$/, "", s)
        return s
    }
    function flush() {
        if (name == "") return
        source = origin
        if (source == "") source = name
        emit_pkg(name, version, source, version, arch)
        name = version = origin = arch = ""
    }
    BEGIN { pkg_count = 0; printf "["; name = version = origin = arch = "" }
    /^P:/ { flush(); name = trim(substr($0, 3)); next }
    /^V:/ { version = trim(substr($0, 3)); next }
    /^o:/ { origin = trim(substr($0, 3)); next }
    /^A:/ { arch = trim(substr($0, 3)); next }
    /^$/ { flush(); next }
    END { flush(); printf "]" }
    ' "$APK_DB"
}

# Picks the first available package source: dpkg-query, then rpm, then the apk
# installed database. Failures become coverage "denied"; nothing available is
# "absent" with an empty package list.
collect_packages() {
    PACKAGE_MANAGER=none
    PACKAGES_JSON='[]'
    COVERAGE_PACKAGES=absent

    if cmd_present "$DPKG_QUERY"; then
        PACKAGE_MANAGER=dpkg
        if PACKAGES_JSON=$(collect_dpkg_packages) && [[ ${PACKAGES_JSON} == \[* ]]; then
            COVERAGE_PACKAGES=ok
        else
            COVERAGE_PACKAGES=denied
            PACKAGES_JSON='[]'
        fi
        return 0
    fi

    if cmd_present "$RPM"; then
        PACKAGE_MANAGER=rpm
        if PACKAGES_JSON=$(collect_rpm_packages) && [[ ${PACKAGES_JSON} == \[* ]]; then
            COVERAGE_PACKAGES=ok
        else
            COVERAGE_PACKAGES=denied
            PACKAGES_JSON='[]'
        fi
        return 0
    fi

    if [[ -f "${APK_DB}" ]]; then
        PACKAGE_MANAGER=apk
        if [[ -r "${APK_DB}" ]] && PACKAGES_JSON=$(collect_apk_packages) && [[ ${PACKAGES_JSON} == \[* ]]; then
            COVERAGE_PACKAGES=ok
        else
            COVERAGE_PACKAGES=denied
            PACKAGES_JSON='[]'
        fi
        return 0
    fi
}

collect_os() {
    OS_ID=""
    OS_VERSION_ID=""
    OS_CODENAME=""
    OS_ID_LIKE=""
    COVERAGE_OS_RELEASE=absent
    local file=""
    if [[ -r "${OS_RELEASE}" ]]; then
        file=${OS_RELEASE}
    elif [[ ${OS_RELEASE} == /etc/os-release && -r "${OS_RELEASE_FALLBACK}" ]]; then
        file=${OS_RELEASE_FALLBACK}
    fi
    if [[ -n $file ]]; then
        parse_os_release "$file"
        COVERAGE_OS_RELEASE=ok
    fi
}

main() {
    local timestamp hostname kernel_release

    timestamp=$(date -u +"%Y-%m-%dT%H:%M:%SZ")
    hostname=$(hostname -f 2>/dev/null || hostname)
    kernel_release=$(uname -r 2>/dev/null || true)

    collect_os
    parse_kernel_package_version
    collect_packages

    hostname=$(json_escape "$hostname")
    kernel_release=$(json_escape "$kernel_release")
    KERNEL_PACKAGE_VERSION=$(json_escape "$KERNEL_PACKAGE_VERSION")
    OS_ID=$(json_escape "$OS_ID")
    OS_VERSION_ID=$(json_escape "$OS_VERSION_ID")
    OS_CODENAME=$(json_escape "$OS_CODENAME")
    OS_ID_LIKE=$(json_escape "$OS_ID_LIKE")

    {
        echo "{"
        echo "  \"version\": ${INVENTORY_VERSION},"
        echo "  \"timestamp\": \"${timestamp}\","
        echo "  \"hostname\": \"${hostname}\","
        echo "  \"os\": {\"id\":\"${OS_ID}\",\"version_id\":\"${OS_VERSION_ID}\",\"codename\":\"${OS_CODENAME}\",\"id_like\":\"${OS_ID_LIKE}\"},"
        echo "  \"kernel\": {\"release\":\"${kernel_release}\",\"package_version\":\"${KERNEL_PACKAGE_VERSION}\"},"
        echo "  \"package_manager\": \"${PACKAGE_MANAGER}\","
        echo "  \"packages\": ${PACKAGES_JSON},"
        echo "  \"coverage\": {\"packages\":\"${COVERAGE_PACKAGES}\",\"os_release\":\"${COVERAGE_OS_RELEASE}\"}"
        echo "}"
    }
}

main "$@"
