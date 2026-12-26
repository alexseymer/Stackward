#!/usr/bin/env bash
# inventory_sh_test.sh — runs scripts/inventory.sh against fixture package
# tools and asserts on the JSON it prints. No host package database needed.
#
# Package managers, os-release, and /proc/version are overridden via
# DPKG_QUERY, RPM, APK_DB, OS_RELEASE, and PROC_VERSION so the real machine
# cannot leak into results.
#
# Usage: scripts/tests/inventory_sh_test.sh

set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
INVENTORY_SH="${ROOT}/scripts/inventory.sh"
FIXTURES="${ROOT}/scripts/tests/fixtures/inventory"
WORK="$(mktemp -d)"
trap 'rm -rf "${WORK}"' EXIT

command -v python3 >/dev/null || { echo "python3 is required (JSON validation)" >&2; exit 2; }
BASH_BIN="$(command -v bash)"

chmod +x "${FIXTURES}/dpkg-query" "${FIXTURES}/dpkg-query-fail" "${FIXTURES}/rpm"

pass=0 fail=0

# new_case <name>: Debian-like defaults; callers then override env / fixtures.
new_case() {
    CASE_DIR="${WORK}/${1}"
    mkdir -p "${CASE_DIR}"
    CASE_DPKG_QUERY="${FIXTURES}/dpkg-query"
    CASE_RPM="${WORK}/no-rpm"
    CASE_APK_DB="${WORK}/no-apk-db"
    CASE_OS_RELEASE="${FIXTURES}/os-release-debian"
    CASE_PROC_VERSION="${FIXTURES}/proc-version-debian"
}

run_inventory() {
    env -i PATH="/usr/bin:/bin" HOME="${WORK}" \
        DPKG_QUERY="${CASE_DPKG_QUERY}" RPM="${CASE_RPM}" APK_DB="${CASE_APK_DB}" \
        OS_RELEASE="${CASE_OS_RELEASE}" PROC_VERSION="${CASE_PROC_VERSION}" \
        "${BASH_BIN}" "${INVENTORY_SH}" >"${CASE_DIR}/result.json" 2>"${CASE_DIR}/stderr.txt"
    CASE_EXIT=$?
    python3 -c 'import json,sys; json.load(sys.stdin)' <"${CASE_DIR}/result.json" >/dev/null
}

# assert_py <name> <python-expression over d>
assert_py() {
    local name="$1" expr="$2" ok=1 err
    if err="$(python3 - "${CASE_DIR}/result.json" "${expr}" 2>&1 <<'PY'
import json, sys
path, expr = sys.argv[1], sys.argv[2]
try:
    d = json.load(open(path))
except Exception as e:
    print(f"invalid JSON: {e}"); sys.exit(1)
if not eval(expr, {"d": d}):
    print(f"assertion false: {expr}"); sys.exit(1)
PY
    )"; then ok=0; fi
    if [[ ${ok} -eq 0 ]]; then
        echo "PASS   ${name}"; pass=$((pass + 1))
    else
        echo "FAIL   ${name}: ${err}"; fail=$((fail + 1))
        sed 's/^/         | /' "${CASE_DIR}/result.json" | head -40
        if [[ -s "${CASE_DIR}/stderr.txt" ]]; then
            echo "         stderr:"
            sed 's/^/         | /' "${CASE_DIR}/stderr.txt" | head -20
        fi
    fi
}

assert_exit0() {
    local name="$1"
    if [[ ${CASE_EXIT} -eq 0 ]]; then
        echo "PASS   ${name}"; pass=$((pass + 1))
    else
        echo "FAIL   ${name}: exit ${CASE_EXIT}"; fail=$((fail + 1))
        sed 's/^/         | /' "${CASE_DIR}/stderr.txt" | head -20
    fi
}

SCHEMA='isinstance(d.get("version"), int) and d["version"] > 0 and isinstance(d.get("timestamp"), str) and d["timestamp"].endswith("Z") and isinstance(d.get("hostname"), str) and isinstance(d.get("os"), dict) and set(d["os"]) == {"id","version_id","codename","id_like"} and isinstance(d.get("kernel"), dict) and set(d["kernel"]) == {"release","package_version"} and d.get("package_manager") in ("dpkg","rpm","apk","none") and isinstance(d.get("packages"), list) and all(set(p) == {"name","version","source","source_version","arch"} and all(isinstance(p[k], str) for k in p) for p in d["packages"]) and set(d.get("coverage", {})) == {"packages","os_release"} and d["coverage"]["packages"] in ("ok","denied","absent") and d["coverage"]["os_release"] in ("ok","absent")'

new_case debian
run_inventory
assert_exit0 "debian: exit 0"
assert_py "debian: valid schema" "${SCHEMA}"
assert_py "debian: package_manager dpkg" 'd["package_manager"] == "dpkg" and d["coverage"]["packages"] == "ok"'
assert_py "debian: os-release parsed" 'd["os"] == {"id": "debian", "version_id": "12", "codename": "bookworm", "id_like": ""} and d["coverage"]["os_release"] == "ok"'
assert_py "debian: installed packages only (rc excluded)" '[p["name"] for p in d["packages"]] == ["libssl3", "empty-src", "weird", "held-pkg"]'
assert_py "debian: libssl3 source is openssl" 'd["packages"][0] == {"name": "libssl3", "version": "3.0.15-1~deb12u1", "source": "openssl", "source_version": "3.0.15-1~deb12u1", "arch": "amd64"}'
assert_py "debian: empty source fields fall back to name/version" 'd["packages"][1]["name"] == "empty-src" and d["packages"][1]["source"] == "empty-src" and d["packages"][1]["source_version"] == "1.2.3-1"'
assert_py "debian: quote/backslash in fields survive JSON" 'd["packages"][2]["source"] == "src\"name" and d["packages"][2]["source_version"] == "1.0\\foo"'
assert_py "debian: hi status is included" 'd["packages"][3]["name"] == "held-pkg"'
assert_py "debian: kernel package version from Debian banner" 'd["kernel"]["package_version"] == "6.1.119-1" and isinstance(d["kernel"]["release"], str) and d["kernel"]["release"] != ""'

new_case rhel
CASE_DPKG_QUERY="${WORK}/no-dpkg-query"
CASE_RPM="${FIXTURES}/rpm"
CASE_OS_RELEASE="${FIXTURES}/os-release-rhel"
CASE_PROC_VERSION="${FIXTURES}/proc-version-other"
run_inventory
assert_exit0 "rhel: exit 0"
assert_py "rhel: valid schema" "${SCHEMA}"
assert_py "rhel: package_manager rpm" 'd["package_manager"] == "rpm" and d["coverage"]["packages"] == "ok"'
assert_py "rhel: os id_like kept" 'd["os"]["id"] == "rocky" and d["os"]["id_like"] == "rhel centos fedora" and d["os"]["codename"] == ""'
assert_py "rhel: epoch omitted when (none), included otherwise" '[(p["name"], p["version"], p["source"], p["source_version"], p["arch"]) for p in d["packages"]] == [("openssl", "3.0.7-24.el9", "openssl", "3.0.7-24.el9", "x86_64"), ("bash", "1:5.1.8-6.el9", "bash", "1:5.1.8-6.el9", "x86_64"), ("kernel", "5.14.0-362.el9", "kernel", "5.14.0-362.el9", "x86_64")]'

new_case alpine
CASE_DPKG_QUERY="${WORK}/no-dpkg-query"
CASE_RPM="${WORK}/no-rpm"
CASE_APK_DB="${FIXTURES}/apk-installed"
CASE_OS_RELEASE="${FIXTURES}/os-release-alpine"
CASE_PROC_VERSION="${FIXTURES}/proc-version-other"
run_inventory
assert_exit0 "alpine: exit 0"
assert_py "alpine: valid schema" "${SCHEMA}"
assert_py "alpine: package_manager apk" 'd["package_manager"] == "apk" and d["coverage"]["packages"] == "ok"'
assert_py "alpine: os from unquoted os-release" 'd["os"]["id"] == "alpine" and d["os"]["version_id"] == "3.20.3"'
assert_py "alpine: origin falls back to name" '[(p["name"], p["version"], p["source"], p["source_version"], p["arch"]) for p in d["packages"]] == [("musl", "1.2.5-r0", "musl", "1.2.5-r0", "x86_64"), ("libcrypto3", "3.3.2-r0", "openssl", "3.3.2-r0", "x86_64"), ("busybox", "1.36.1-r15", "busybox", "1.36.1-r15", "x86_64")]'

new_case no_pm
CASE_DPKG_QUERY="${WORK}/no-dpkg-query"
CASE_RPM="${WORK}/no-rpm"
CASE_APK_DB="${WORK}/no-apk-db"
run_inventory
assert_exit0 "no package manager: exit 0"
assert_py "no package manager: valid schema" "${SCHEMA}"
assert_py "no package manager: none / absent / empty list" 'd["package_manager"] == "none" and d["packages"] == [] and d["coverage"]["packages"] == "absent"'

new_case dpkg_denied
CASE_DPKG_QUERY="${FIXTURES}/dpkg-query-fail"
run_inventory
assert_exit0 "failing dpkg-query: exit 0"
assert_py "failing dpkg-query: valid schema" "${SCHEMA}"
assert_py "failing dpkg-query: coverage denied, empty packages" 'd["package_manager"] == "dpkg" and d["packages"] == [] and d["coverage"]["packages"] == "denied"'

new_case quoted_os
CASE_OS_RELEASE="${FIXTURES}/os-release-quoted"
run_inventory
assert_exit0 "quoted os-release: exit 0"
assert_py "quoted os-release: valid schema" "${SCHEMA}"
assert_py "quoted os-release: quotes stripped" 'd["os"] == {"id": "debian", "version_id": "12", "codename": "bookworm", "id_like": "debian"}'

new_case kernel_ubuntu
CASE_PROC_VERSION="${FIXTURES}/proc-version-ubuntu"
run_inventory
assert_exit0 "ubuntu kernel: exit 0"
assert_py "ubuntu kernel: valid schema" "${SCHEMA}"
assert_py "ubuntu kernel: version after Ubuntu, not gcc" 'd["kernel"]["package_version"] == "6.8.0-49.49-generic"'

new_case kernel_other
CASE_PROC_VERSION="${FIXTURES}/proc-version-other"
run_inventory
assert_exit0 "other kernel: exit 0"
assert_py "other kernel: valid schema" "${SCHEMA}"
assert_py "other kernel: gcc Debian banner is not a kernel version" 'd["kernel"]["package_version"] == ""'

new_case os_release_absent
CASE_OS_RELEASE="${WORK}/missing-os-release"
run_inventory
assert_exit0 "missing os-release: exit 0"
assert_py "missing os-release: coverage absent, empty os fields" 'd["coverage"]["os_release"] == "absent" and d["os"] == {"id": "", "version_id": "", "codename": "", "id_like": ""}'

echo
echo "inventory.sh tests: ${pass} passed, ${fail} failed"
[[ ${fail} -eq 0 ]]
