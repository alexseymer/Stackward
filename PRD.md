# PRD: Stackward — A Read-Only Health Check for Your Own Linux Hosts

**Revised 2026-11-12 — scope narrowed (decisions D5–D8, §10).** v1 is a read-only
health check. It no longer runs actions on hosts, no longer includes an on-device
model, no longer ships the older log/Proxmox features, and covers Linux hosts only.
Earlier revisions (2026-10-23, decisions D1–D4) are kept in §10. Where this spec
asks for something the code doesn't do yet, §11 lists the gap; treat §11 as the
authoritative "spec is ahead of code" list.

## 1. Summary

**One sentence:** Stackward tells a solo operator, from their phone and within
10 seconds of a fingerprint, whether any of their Linux hosts has a problem right
now — and changes nothing on those hosts.

**The job:** "Is something wrong right now? Should I open the laptop?"

**How it works:**
1. One-time setup: the app connects to a host over SSH, installs its own key
   and the check script `~/.stackward/check.sh`, then forgets the setup secret.
2. When the user opens a host and confirms with biometric, the phone runs
   `check.sh` over SSH.
3. The script returns **structured issues** as JSON (disk full, failed service,
   risky SSH config, …), each optionally with a line of manual advice.
4. The phone shows the issues, worst first. Advice is text the operator can read
   and copy; the app never runs it.

**Product invariants** (always true):

1. **Nothing about the user's infrastructure leaves the device** except over
   SSH to the user's own hosts. No cloud, no SaaS, no telemetry, no model
   downloads. The one inbound exception: the phone downloads *public*
   vulnerability data as whole bulk files over HTTPS. It never sends a package
   name, version, hostname or inventory to any service (D9).
2. **No background access.** Every SSH session to a host happens while the
   user is in the app and has confirmed with biometric. Nothing connects to a
   host on a schedule or while the phone is locked (D1).
3. **Read-only.** The app changes nothing on a monitored host except its own
   footprint: its public key in `authorized_keys`, `~/.stackward/check.sh` and
   `~/.stackward/inventory.sh`.
   It runs no remediation, restarts nothing, and never executes text that came
   from the host (D5).
4. **No elevated privileges.** The agent user needs no `sudo`. Everything the
   check reads is readable by an ordinary account (plus, optionally, membership of
   the `systemd-journal` group and a read ACL on Docker logs).

**Core principle — the Linux way** ([docs/PRINCIPLES.md](docs/PRINCIPLES.md)): small, focused programs that
work together and talk in plain text, built in the open and released early and often. `check.sh` is a standalone
filter (text in the environment, JSON on stdout); the app is one consumer of it. Where a change conflicts with
this, it needs a written reason.

## 2. Goals

- **One-time setup:** connect once with a password or private key; the app
  installs its public key and `check.sh`, verifies key login, and wipes the
  setup secret — never stored.
- **On-demand checks:** run `check.sh` on a host when the user asks; show
  structured issues in under 10 seconds.
- **Trustworthy results:** never show "all clear" for something the check could
  not read; an unreachable or stale host is shown as such, not as healthy.
- **Known vulnerabilities (§5.5):** keep an encrypted inventory of each host's
  installed packages on the phone, updated separately from the health check,
  and scan it on the phone against distro security data. Show which packages
  have known CVEs and whether a fixed version exists.
- **Reach LAN-only hosts:** jump host (bastion as relay, not as a monitored
  server) and optional port knocking.
- **Recover from loss:** panic revoke on the phone, and a documented admin
  procedure on the host.

## 3. Non-Goals (v1)

- **No actions on hosts.** No restart, cleanup, update or reboot, and no "apply"
  button. Advice is text only (D5).
- **No on-device AI model.** No summaries, no model download or import (D7).
- **No log analysis on the phone.** `check.sh` runs on the host; the phone shows
  what it reports.
- **No Proxmox- or Docker-specific monitoring.** Proxmox and Docker hosts are
  checked as plain Linux hosts (D8). Proxmox API access and VM/LXC views are out.
- **No background monitoring or push alerts** (D1).
- **No patching.** The CVE scan reports and gives a fixed version as advice
  text; it never upgrades anything (D5).
- **No per-package vulnerability lookups** against online APIs (OSV query API,
  NVD API, vendor scanners). Only whole public feeds are downloaded (D9).
- **No CVE scan of non-distro software** in the first cut: containers and
  images, snaps, Flatpaks, language packages (pip, npm, …), binaries outside
  the package manager. The scan reports them as not covered rather than
  ignoring them (D11).
- **No team/multi-operator mode,** no accounts, no cloud or server fallback.
- **No iOS.** Android only. No Play Store in v1; distribution is a signed dogfood
  APK from GitHub Releases, installed with `adb install -r`.
- **No broad privilege.** Connecting as root or a sudo-capable user is allowed,
  but onboarding detects it, warns, and requires explicit acknowledgment
  (recorded in the audit log).

## 4. Users

**Primary (ICP, revised 2026-12-18 to match D5–D8):** a solo homelab operator,
one person running their own Linux hosts (usually a handful to a few dozen,
Proxmox and Docker hosts counted as plain Linux). They want one answer on an
Android phone: "Is something wrong right now? Should I open the laptop?"
They want it in under 10 seconds after a fingerprint and with nothing installed
on the host except a small read-only `check.sh`.

What sets this operator apart:

- **Read-only on purpose.** They do not want a phone app that *can* change a
  host. No terminal, no restarts, no container control. Having fewer features
  is the reason they choose Stackward.
- **Agentless and no SaaS.** No daemon, no open port, no cloud relay. SSH key in
  the Android Keystore, and nothing leaves the phone except over their own SSH.
- **Phone first, on demand.** They check when they want to. They do not want
  push alerts or a dashboard that is always on (D1).

**Not the ICP:**

- Operators who want to *act* from the phone (terminal, Docker control). A
  direct alternative serves them better:
  [Meows – SSH Monitor](https://play.google.com/store/apps/details?id=com.meows.android)
  (Play Store, updated 2026-10-21) is agentless over SSH and adds a terminal and
  Docker control. It has more features than Stackward.
- Operators who prefer a CLI or an AI assistant over an app. homebutler
  ([source](https://github.com/Higangssh/homebutler)) is a different approach:
  CLI/MCP instead of an app, also over SSH.
- Teams, small businesses and multi-operator setups. Users who want logs,
  AI summaries or Proxmox API views (all dropped 2026-11-12).

**Watchlist** (as of 2026-12-18):
[nodevigil](https://github.com/MGS1994/nodevigil) has 8★ (under 10), was
last pushed 2026-12-17, and is Android plus agentless SSH, so it is the
closest new overlap. fewshell (50★, last push 2026-06-11) and termipod (6★)
were dropped from the list.

**Secondary:** none. No small-business or team story. A personal MIT-licensed
tool, not ready for outside contribution.

## 5. Core Concepts

### 5.1 The check script (`~/.stackward/check.sh`)

A dependency-free bash script on each monitored host. It runs unprivileged as
the SSH user, reads system state, and prints one JSON document. It never
changes anything.

**Output contract** (parsed by `CheckScriptParser`; target shape, see §11 R2):

```json
{
  "timestamp": "2026-11-12T09:14:02Z",
  "hostname": "web-01",
  "coverage": {"journal": "ok", "docker": "absent", "systemd": "ok"},
  "issues": [
    {"type": "disk", "severity": "critical", "message": "/var at 96% capacity",
     "advice": "Free space under /var, e.g. journalctl --vacuum-time=7d"},
    {"type": "security", "severity": "critical", "message": "SSH password authentication enabled",
     "advice": "Set PasswordAuthentication no in sshd_config (at the console, not over this connection)"}
  ]
}
```

- `severity` ∈ `critical | high | medium`.
- `advice` is optional text, shown to the operator and never executed.
- `coverage` states what the script could and could not read (`ok`, `denied`,
  `absent`), so "no issues" is never claimed for a check that didn't run.
- Older copies that still send `suggestions[]` are parsed and the field ignored.

**What it detects** (defaults; each threshold can be overridden through an
environment variable of the same name):

| Area | Check | Severity |
|---|---|---|
| Disk | any real mounted filesystem > `DISK_WARNING_PCT` (85) | high |
| Disk | any real mounted filesystem > `DISK_CRITICAL_PCT` (95) | critical |
| Memory | used > `MEM_WARNING_PCT` (80) | high |
| Services | each failed systemd unit | critical |
| | *(app)* operator can ignore named units per host on the phone; checks still report them | |
| Security | `PasswordAuthentication yes` in `sshd_config` | critical |
| Security | more than 20 listening TCP ports | medium |
| Logs | more than 5 `err`-priority entries in the last `SYSTEMD_JOURNAL_LINES` (100) journal lines | medium |
| System | reboot required (`/var/run/reboot-required`) | high |
| System | `apt-get -s upgrade` reports one or more pending security updates (`check.sh` v4) | medium |

"Real" excludes pseudo and read-only filesystems such as snap loop mounts.
Docker (exited containers) is reported on a best-effort basis when readable; it is
not a v1 requirement (D8). Pending apt security updates also feed the dashboard
status "Updates needed" (D13). Candidate checks for later: swap, firewall state,
service restart counts, time sync, certificate expiry, backup age.

**Delivery:** the app installs `check.sh` during onboarding as the SSH user (no
root needed) and replaces it when the app's bundled version is newer (D2). The
optional admin script `scripts/bootstrap_linux.sh` only grants extra *read*
access (journal group, Docker log ACL) and installs the credential-lifecycle
helpers (§5.3).

### 5.2 Read-only guarantee

Nothing in the app can change a host's state beyond its own footprint:

- The only commands the phone sends are: `bash ~/.stackward/check.sh`;
  `bash ~/.stackward/inventory.sh`; the onboarding steps that install the
  public key, `check.sh` and `inventory.sh`; the login probe; and key
  rotation/revocation.
- There is no catalog of runnable actions, no "apply" path, no model, and no
  sudoers helper for remediation. Text from the host (messages, advice, unit
  names) is data for display only and is never executed or interpreted.
- A compromised or buggy `check.sh` can at worst show misleading text or hide a
  problem. It cannot make the phone run anything, because the phone has no code
  path that executes host-supplied content.

### 5.3 Identity, credentials, and setup

**Onboarding (in the app):**
1. The operator creates an SSH account on the host — recommended:
   `sudo adduser stackward-agent` (low privilege, no sudo).
2. In the app: host, port, username, and a one-time password or private key;
   optionally a jump host and a port-knock sequence.
3. The app connects, pins the host key (trust on first use), detects whether
   the account is elevated (root or passwordless sudo) and, if so, requires an
   explicit acknowledgment.
4. The app installs its public key into `~/.ssh/authorized_keys`, installs
   `check.sh` (D2), verifies key-based login, and wipes the password or private
   key from memory. Nothing from step 2 is stored.
5. Optional: run `scripts/bootstrap_linux.sh` as root to grant journal/Docker log
   read access and to install the revoke helpers.

**Keys and biometric:**
- The device SSH key lives in Android Keystore (hardware-backed where
  available), cannot be exported, and requires biometric for every use. Each
  SSH session therefore requires one biometric confirmation, which is what
  enforces invariant 2.
- Biometric data never leaves the device; it only unlocks local key use.
- Panic revoke removes the key from hosts it can still reach and wipes all
  local credentials, pins and results. Removing a host from the phone (swipe
  on the dashboard, or delete on host detail) deletes that host's profile,
  pins, check results, inventory and CVE findings. It does not change the
  server. Key rotation is supported.

### 5.4 Connectivity

- **Direct SSH** to reachable hosts.
- **Jump host:** phone → bastion → internal host via SSH channel forwarding.
  The bastion is a relay only and is not a monitored host. Each hop's key is
  pinned separately.
- **Port knocking** (optional) before connecting.
- **Host key pinning:** a changed key is refused and surfaced to the user;
  re-pinning is a deliberate user action.
- **Retries:** failed connections retry with backoff while the check is in
  progress. There is no background retry or schedule.

### 5.5 Software inventory and CVE scan

Three parts, each usable without the others (the Linux way):

```
host                         phone
inventory.sh ──SSH──▶  encrypted inventory ─┐
                                            ├─▶ scanner (pure, offline) ─▶ findings
HTTPS (public) ──────▶  vulnerability feeds ─┘
```

**1. Inventory (`~/.stackward/inventory.sh`).** A second dependency-free bash
script, separate from `check.sh`. It runs unprivileged (dpkg/rpm/apk databases
are world-readable), changes nothing, and prints one JSON document:

```json
{
  "timestamp": "2026-12-19T09:14:02Z",
  "hostname": "pve-01",
  "os": {"id": "debian", "version_id": "12", "codename": "bookworm", "id_like": ""},
  "kernel": {"release": "6.8.12-4-pve", "package_version": "6.8.12-4"},
  "package_manager": "dpkg",
  "packages": [
    {"name": "libssl3", "version": "3.0.15-1~deb12u1",
     "source": "openssl", "source_version": "3.0.15-1~deb12u1", "arch": "amd64"}
  ],
  "coverage": {"packages": "ok"}
}
```

- `dpkg-query -W` with binary *and* source package name and version. Debian
  and Ubuntu advisories are keyed by source package. `rpm -qa` with epoch and
  `SOURCERPM`. `apk` from `/lib/apk/db/installed`.
- The app installs and refreshes it like `check.sh` (D2). It is a separate file
  so the 10-second health check stays small and fast.
- **Updated separately from the check.** A host's inventory is refreshed by its own
  action ("Update inventory"), or as an optional extra step after a check.
  The dashboard also has "Update all inventories": one unlock, then each host
  in turn. That action is separate from the health check and does not download
  feeds. It uses the same SSH session rules (biometric, D1), with no background
  runs.

**2. Encrypted inventory store (phone).** One file per host in app-private
storage, AES-256-GCM. The key is a non-exportable Android Keystore AES key that
is *not* bound to biometric use, so a re-scan after a feed update needs no SSH
and no fingerprint. The app has no app-wide unlock (the biometric protects the
SSH key only), so anyone holding the unlocked phone can view inventory and
findings, like the check results today. Scan findings are
stored the same way. Panic revoke and removing a host delete both. The app has
`allowBackup="false"`, so neither leaves the phone in a backup. The inventory is
an attacker's map of the host, so it is treated like the check results.
`EncryptedSharedPreferences` (deprecated, and a poor fit for hundreds of KB) is
not used for it.

**3. Vulnerability feeds (phone).** Public data only, downloaded whole over
HTTPS, stored unencrypted in a local SQLite database, and limited to the distro
releases found in at least one inventory. The sources (D10, checked 2026-12-19):

| Distro | Source | Upstream author | Download |
|---|---|---|---|
| Debian (and Proxmox VE base) | OSV export `storage.googleapis.com/osv-vulnerabilities/Debian/all.zip`, then incremental via `Debian/modified_id.csv` + `Debian/<id>.json` | Debian Security Tracker: only the `DEBIAN-CVE-*` records are imported. They cover every release, including CVEs without a fix yet; DSA/DLA repeat them | ≈ 93 MB once, then small deltas |
| Ubuntu | Canonical OVAL per release, `security-metadata.canonical.com/oval/com.ubuntu.<codename>.cve.oval.xml.bz2` | Ubuntu Security Team | ≈ 14–15 MB per release. Not the OSV export, which is ≈ 970 MB for all releases |
| Alpine | OSV `Alpine/all.zip` | Alpine secdb | ≈ 10 MB |
| RHEL / Rocky / AlmaLinux | OSV `Red Hat/`, `Rocky Linux/`, `AlmaLinux/` `all.zip` | Red Hat CSAF, Rocky Apollo, AlmaLinux errata | ≈ 32 / 7 / 8 MB |
| SUSE / openSUSE | OSV `SUSE/`, `openSUSE/` `all.zip` | SUSE security | ≈ 54 / 24 MB |
| Priority signal | CISA KEV `www.cisa.gov/sites/default/files/feeds/known_exploited_vulnerabilities.json` | CISA | small, refreshed with feeds |
| Severity score (all distros, fallback) | NVD JSON 2.0 yearly feeds `nvd.nist.gov/feeds/json/cve/2.0/nvdcve-2.0-<year>.json.gz`, then `nvdcve-2.0-modified.json.gz` | NIST NVD (NVD and CNA scores) | 2–57 MB per CVE-ID year, ≈ 250–300 MB for all years; only years with a match are fetched, and only a score table is kept. Updates ≈ 4 MB |
| (later) Priority signal | FIRST EPSS daily CSV | FIRST | URL not yet confirmed |

Arch and Fedora are not in OSV and are unsupported for now: shown as "not
covered", never as clean.

**Why distro data and not NVD:** distros backport security fixes without
changing the upstream version, so matching upstream versions against NVD CPE
ranges reports fixed packages as vulnerable. NVD's own enrichment is also
incomplete: since 2026-04-15 it enriches mainly KEV, federal-use and
critical software, and moved pre-2026-03 backlog to "Not Scheduled"
(nist.gov/itl/nvd). NVD is not used for matching, only as a fallback source
for severity scores (below).

**Severity score.** Every finding gets one score, chosen in this order:

1. The distro's own CVSS score, where the feed has one. Ubuntu OVAL carries
   `cvss_score`/`cvss_vector`/`cvss_severity` per CVE (checked 2026-12-19).
   Red Hat and SUSE OSV records carry CVSS vectors.
2. NVD feed: the NVD (Primary) score, else the CNA (Secondary) score. This is
   needed for Debian, whose OSV records carry no CVSS, only an urgency that is
   often "not yet assigned".
3. Within a source, CVSS v3.x base score first (widest coverage), then v4.0,
   then v2.
4. Otherwise the distro's priority/urgency label (e.g. Debian `high`, Ubuntu
   `medium`), marked as a label rather than a score.
5. Otherwise **unscored**. The finding is still shown, never hidden.

Bands follow the CVSS qualitative scale: **critical** 9.0–10.0, **high**
7.0–8.9, **medium** 4.0–6.9, **low** 0.1–3.9. Each finding shows the score, its
version and its source ("CVSS 3.1 9.8 · NVD").

The NVD yearly feeds are grouped by CVE-ID year, so the phone fetches only the
years that appear among its matches. That needs no query: it still downloads
whole files. Only `CVE-ID → score, vector, version, source` is kept.

Feed updates are on demand ("Update vulnerability data") and show the feed's age. On a
metered network the app names the download size and asks before every update. They touch no host, so a later
background refresh would not conflict with D1, but it is not in the first cut.
Feed files are untrusted input: size caps before and during unzip, schema
validation, nothing executed. OSV is not signed, so integrity rests on TLS
(§8).

**4. Scanner (phone, pure function).** `scan(inventory, feed) → findings`, offline,
deterministic, unit-testable with fixtures. It runs whenever a host's inventory
or the feed changes.

- Maps `os.id`/`version_id` to a feed (`debian` 12 → OSV `Debian:12`, `ubuntu`
  `noble` → OVAL noble, …). An unknown distro gives "not covered".
- Matches by **source** package and compares versions with the distro's own
  rules: dpkg (epoch, `~`), rpm (epoch:version-release), apk. Each rule gets a
  Kotlin implementation tested against published vectors.
- A finding has the CVE ID, package, installed version, fixed version or "no fix
  yet", the severity score and band (above), and a **KEV** flag. Advice
  text: "Upgrade `openssl` to ≥ 3.0.15-1~deb12u2". It is never executed.
- Kernel: checked only when a Debian `linux-image-*` package is installed and no
  Proxmox kernel is running; header packages alone (containers, Proxmox) would
  give hundreds of false findings. Otherwise the kernel is shown as not covered.
  The running kernel is matched by `kernel.package_version`. "Installed
  kernel newer than running" is its own finding (reboot pending).
- Packages from repos the feed does not cover (e.g. `pve-*`, `docker-ce`,
  third-party repos) are counted and shown as "not covered".

**Display (D12, D13).** Host detail lists **every applicable CVE** in a
"Vulnerabilities" section separate from the health issues. Each finding is
coloured by its severity band: critical, high, medium, low, unscored. The list
shows "Fix available" first, then "No fix yet"; within each group, sorting is
by band, then score, with KEV-listed CVEs pinned to the top of their band and
marked "known exploited". Filters for band and for "fix available". Each finding
shows its score and source; the section header shows the inventory age and feed
age. Honesty rules as in §2: no inventory, no feed for this distro, or a stale
inventory (> 7 days) or feed (> 3 days) is shown as such, never as "0 CVEs".

On the dashboard, each host shows its CVE count per band (e.g. "2 critical ·
5 high · 31 other"), with the badge coloured by its worst band and a KEV marker
if any finding is known exploited. Missing or outdated CVE data does not change
the health status; the CVE line says so (including for Ubuntu, which is not
covered yet). A host is "Updates needed" when apt reports pending security
updates, or when a critical or KEV-listed CVE has a fix available. Without a
fix the CVE is still listed, coloured and counted. Status order: unreachable,
never checked, stale, other issues, updates needed, clean.

## 6. Key User Stories (v1 acceptance)

1. **First connect** — I create `stackward-agent`, enter the host and the
   one-time password in the app, and it installs its key and `check.sh` and
   wipes the password. If I use root or a sudo user, the app warns me and I
   must acknowledge.
2. **Dashboard glance** — I open the app and see every host with its worst
   severity from its *last* check and how long ago that was. Hosts that are
   unreachable or stale are shown as such, never as healthy.
3. **Quick check** — I tap "Check now", confirm with my fingerprint, and see
   issues in under 10 seconds: disk at 96%, a failed unit, SSH password auth
   still on. If the check couldn't read something, it says so.
4. **Advice** — Each issue may carry one line of advice that I can read and copy
   to run myself at a terminal. The app never runs it.
5. **Through a jump host** — I onboard an internal host via a bastion; the
   bastion only relays and doesn't appear as a monitored host.
6. **Lost phone** — From a trusted machine I can remove the device key from my
   hosts (clear the agent's `authorized_keys`); on the phone, panic revoke wipes everything
   local.

## 7. Success Metrics

How each metric is measured, and the scenarios that must pass for v1, are in
[docs/ACCEPTANCE.md](docs/ACCEPTANCE.md).

- **Install-to-first-check:** fresh host to first check results in under 5
  minutes, with no admin script required.
- **Check latency:** under 10 seconds from biometric confirmation to results
  on a reachable host.
- **Privacy:** a network audit shows no traffic except SSH to the user's own
  hosts.
- **Read-only:** a host-side audit of a full session shows no command other than
  the documented ones (§5.2) and no file changes beyond the app's footprint.
- **False positives:** at most 20 per 100 flagged issues during dogfooding.
- **Dogfood:** the author uses it weekly and reaches for it instead of a
  laptop for "what's wrong?"

## 8. Risks & Mitigations

The full threat model (assets, trust boundaries, per-threat mitigation and proof) is in [docs/THREAT_MODEL.md](docs/THREAT_MODEL.md); the table below is the summary.

| Risk | Mitigation |
|---|---|
| Compromised or buggy `check.sh` hides a problem or shows misleading text | It cannot make the phone run anything (§5.2); `coverage` shows what wasn't read; the script is installed and refreshed by the app, and its integrity is the operator's host-security responsibility |
| Compromised jump host tries to MITM inner hosts | Per-hop host key pinning; key changes refused |
| Heuristic false positives or false "all clear" | Real-filesystem filtering, tests with fixtures, `coverage` reporting; false-positive rate tracked during dogfooding |
| Setup password exposure | Used once, held only in memory, wiped after key install whether setup succeeds or fails |
| Operator connects as root / passwordless sudo | Elevation detected at onboarding; explicit acknowledgment, recorded in the audit log |
| Lost or stolen phone | Key needs biometric for every use and is invalidated by biometric re-enrollment; no unattended key use (invariant 2); panic revoke and clearing `authorized_keys` on the host |
| Installed `check.sh` drifts from the app's version | App replaces it when its bundled version is newer; `scripts/verify_check_sh_sync.sh` guards copies in the repo |
| Biometric fatigue when checking many hosts | One confirmation unlocks the key for 60 s, so "Check all" asks once (Q1) |
| Inventory on a lost phone reveals each host's attack surface | AES-GCM with a Keystore key, no backups, deleted by panic revoke and by removing the host (§5.5). Remaining risk: an unlocked phone shows it, there is no app-wide unlock |
| Feed download leaks what the user runs | Only whole bulk files are fetched; no query carries package, version or host data (D9). The download itself still shows that a Stackward-like client uses Debian/Ubuntu feeds |
| Tampered or poisoned feed hides or invents CVEs | HTTPS only, fixed host list, schema and size checks; feeds are never executed. OSV is unsigned; TLS is the trust anchor (accepted for v1) |
| False positives from backports, false negatives from uncovered software | Distro feeds with distro version rules, not NVD (D10); uncovered packages and distros are shown as "not covered" |
| Large first download (Debian ≈ 93 MB, NVD score years up to ≈ 300 MB) | Only releases and CVE-ID years that are needed; confirmation on metered networks; incremental updates afterwards (OSV `modified_id.csv`, NVD `modified` feed); only a score table is stored |
| Many CVEs bury the important ones | "Fix available" listed before "No fix yet"; severity bands, KEV pinned to the top of its band, filters; dashboard shows counts per band |

## 9. Status

The check script, multi-host dashboard and key/host-pinning layer are
implemented. The 2026-11-12 narrowing (D5–D8) is done: the older Logs/Analyzer
screens, the on-device model, the Proxmox API code, the action catalog, its
sudoers helper and background polling (D1) are removed. Inventory and CVE scan
(§5.5, D9–D13) are built with JVM unit tests. On a device, INV-2b and FAIL-5
passed on 2026-12-08 (build 29); a smoke run on 2026-12-09 (build 30) was on a
Pixel 8. See the sign-off log in [docs/ACCEPTANCE.md](docs/ACCEPTANCE.md).
Inventory, feed download and the CVE screens are not device-verified. The v1
gate is D13. Ubuntu CVE support (V7) is the first work after v1.

## 10. Decisions

| Topic | Decision |
|---|---|
| Core agent | Shell script (`check.sh`), not a daemon; run by the phone on demand |
| Recommended identity | `stackward-agent`: dedicated low-privilege Linux user, no sudo |
| Jump host role | Relay only, not a monitored host |
| Distribution | Signed dogfood APK on GitHub Releases, installed with `adb install -r`; no Play Store |
| **D1 (2026-10-23) Background checks** | **None.** Checks run only in-app after biometric. Considered and not chosen: a second, server-restricted key (`authorized_keys` `restrict,command="bash ~/.stackward/check.sh"`) usable unattended for polling and alerts — the path to revisit if background monitoring comes back. |
| **D2 (2026-10-23) `check.sh` delivery** | The app installs and updates it during onboarding as the SSH user. |
| **D5 (2026-11-12) v1 is read-only** | The app runs no actions on hosts. Suggestions become per-issue advice text, never executed. This supersedes D3 and D4, the phone-side action catalog and risk gate, and the earlier "gated improvements" scope. |
| **D6 (2026-11-12) Remove the older subsystems** | The Logs screen, Log Analyzer, hourly log digest, Gemma-proposed shell commands (`PermissionEngine`, tiers, `CapabilityPack`), and the Proxmox API/token code are deleted from the app (kept in git history). |
| **D7 (2026-11-12) No on-device model in v1** | No summaries, no model download or import. Can return after v1 as an optional layer, with its own prompt-injection, integrity and evaluation work. |
| **D8 (2026-11-12) Linux hosts only** | Proxmox and Docker hosts are checked as plain Linux hosts. Proxmox- and Docker-specific checks are future work and need a privilege design first. |
| **D9 (2026-12-19, confirmed 2026-12-21) Public vulnerability data may be downloaded** | Invariant 1 is narrowed to "nothing about the infrastructure leaves the device". The phone may fetch public feeds in bulk over HTTPS. Per-package API queries (OSV `/v1/query`, NVD API) are not used, because they would send the inventory to a third party. Considered, not chosen: the host downloads feeds (needs internet on every host and a bigger host footprint); matching on the host (turns `inventory.sh` into a scanner and moves feed handling to each host). |
| **D10 (2026-12-19, confirmed 2026-12-21) Distro advisories, not NVD** | Match against each distro's own data (via OSV exports, or Canonical OVAL for Ubuntu) with distro version rules. NVD is not used for matching, because of backport false positives and incomplete enrichment. NVD feeds are used only as a fallback source of severity scores (§5.5). CISA KEV is used as a "known exploited" flag. |
| **D11 (2026-12-19, confirmed 2026-12-21) Distro packages only, rollout order** | First cut: Debian (covers Proxmox VE base), then Ubuntu, then Alpine and the RHEL family, then SUSE. Everything else is shown as not covered. |
| **D12 (2026-12-21) Show all CVEs, highlighted by score** | Every applicable CVE is listed, coloured by CVSS band (critical/high/medium/low/unscored); the score comes from the distro feed, else NVD, else the distro label (§5.5). The dashboard shows counts per band; a critical or KEV-listed CVE counts as "has a problem" only when a fix is available (refined 2026-12-22). Replaces the 2026-12-19 proposal to flag only KEV-listed CVEs with a fix. |
| **D13 (2026-12-22) Updates needed, fix-first list, update-all, v1 gate** | Dashboard status "Updates needed" when apt reports pending security updates (`check.sh`) or a critical / known-exploited CVE has a fix. Order: unreachable, never checked, stale, other issues, updates needed, clean. Missing or outdated CVE data keeps the health status and is said on the CVE line (also for Ubuntu). Host detail lists "Fix available" first, then "No fix yet", each by severity; every CVE is still shown (D12). Dashboard "Update all inventories": one unlock, sequential, separate from the health check, no feed download. v1 acceptance gate, on a signed dogfood build (app storage for ONB-2, CVE-9 and SEC-1 is inspected on a debug build of the same commit, see ACCEPTANCE.md §1): core scenarios (onboarding, health check, biometric, read-only, inventory, CVE scan, panic revoke) plus jump host, port knock and a short traffic capture. Scenario IDs are in [docs/ACCEPTANCE.md](docs/ACCEPTANCE.md) §10. Everything else, including the password-sealed key for older phones, is listed as untested and does not block v1. Ubuntu CVE support (V7) is the first work after v1. |
| Considered, not chosen (2026-11-12) | A tool-calling model with a server-side API, voice control and iOS (issue #103). Different architecture, with a server component to build and secure; revisit only after v1 proves the core job. |

## 11. Spec ahead of code (status as of 2026-11-20)

| # | Gap | Where |
|---|---|---|
| G1 ✅ | Remove background SSH: per-host "Auto 4h" polling (`CheckWorker`, `PollingMode`), critical notifications (`CheckNotifier`, `POST_NOTIFICATIONS`), and the hourly `LogDigestWorker` | `check/`, `logs/`, `ui/dashboard/`, manifest — **done** (#119) |
| G2 ⚠️ | Bind SSH signing to the user's presence. **Built** (#131): the Keystore key needs a strong biometric and stays usable for a 60 s unlock window (Q1); phones without one use a password-sealed key (Q2). **INV-2b and FAIL-5 passed on a device** (2026-12-08, build 29; sign-off log in ACCEPTANCE.md; #85). FAIL-6 (password-sealed key) is untested and does not block v1 (D13). | `crypto/AgentKeyManager`, `security/AppUnlock`, `ui/security/BiometricGate` |
| G3 ✅ | Onboarding installs `check.sh` (bundled as an app asset) and refreshes it when the bundled version is newer; extend `scripts/verify_check_sh_sync.sh` to cover the bundled copy | `onboarding/OnboardingFlow` — **done** (#122) |
| G4 ✅ | Delete the stale bundled `assets/scripts/bootstrap_linux.sh` and the unused `BootstrapRunner` | `app/src/main/assets/scripts/`, `onboarding/` — **done** (#117) |
| R1 ✅ | **Remove the older subsystems (D6, D7, D8):** Logs and Analyzer screens, `logs/`, `inference/` (incl. the MediaPipe dependency and model download), `proxmox/`, `permissions/` tiering (`PermissionEngine`, `CapabilityPack`, `Tier1Rules`), related Settings and navigation | `ui/`, `logs/`, `inference/`, `proxmox/`, `permissions/`, `build.gradle.kts` — **done** (#117) |
| R2 ✅ | **Make the app read-only (D5):** replace `suggestions[]`, `CheckActionCatalog`, `CheckSuggestionGate`, the Apply/confirm flow and audited execution with per-issue `advice`; add `coverage` to the `check.sh` output; drop the `stackward-check-action` and `stackward-onetimer` helpers and the catalog/helper parity guard | `check/`, `ui/dashboard/`, `scripts/` — **done** (#118, #126) |
| R3 ✅ | `check.sh` accuracy: exclude pseudo/loop filesystems, escape JSON, report `coverage`, fix mismatched thresholds and the stale header (the check.sh cleanup issue) | `scripts/check.sh` + embedded copy — **done** (#120) |
| R4 ✅ | Dashboard honesty: unreachable and stale states, "check all" | `ui/dashboard/` — **done** (#121) |
| R5 ✅ | Docs: after R1/R2, update `docs/ARCHITECTURE.md`, `docs/PHASES.md`, `docs/USER_STORIES.md`, `docs/ACCEPTANCE.md` and the README so they describe only what ships | docs — **done** (this docs pass) |

**CVE scan (§5.5, D9–D13, confirmed 2026-12-21): V1–V6 and V8 built, not device-verified; V7 open (first work after v1)**

| # | Gap | Where |
|---|---|---|
| V1 ✅ | `scripts/inventory.sh` (dpkg first, then rpm, apk), bundled as an asset, installed and refreshed like `check.sh`; extend the sync guard | `scripts/`, `assets/`, `onboarding/` |
| V2 ✅ | Encrypted per-host inventory and findings store (Keystore AES-GCM, file-based); delete on panic revoke and host removal | new `vuln/` package, `security/PanicRevokeService` |
| V3 ✅ | Version comparators: dpkg, rpm, apk, with published test vectors | `vuln/` |
| V4 ✅ | Feed sync: OSV Debian bulk + incremental, KEV, NVD score years + `modified` feed (score table only); size caps, schema checks, SQLite store, feed age | `vuln/` |
| V4b ✅ | Severity resolver: distro CVSS → NVD Primary → CNA → distro label → unscored; CVSS band mapping; tests | `vuln/` |
| V5 ✅ | Scanner (pure function) + fixtures, including kernel and "not covered" handling | `vuln/` |
| V6 ✅ | UI: "Update inventory", "Update all inventories", "Update vulnerability data", Vulnerabilities section with "Fix available" then "No fix yet", severity colours, filters, dashboard counts per band, "Updates needed" (D12, D13) | `ui/dashboard/`, `ui/settings/` |
| V7 | Ubuntu via Canonical OVAL (streaming XML parser); then Alpine/RHEL family/SUSE via OSV. First work after v1 (D13). | `vuln/` |
| V8 ✅ | Docs: THREAT_MODEL (inventory asset, feed trust boundary), ARCHITECTURE, ACCEPTANCE, README | `docs/` |

**Decided 2026-11-14**

- **Q1 → one confirmation for all hosts.** A strong-biometric prompt (or the key password) unlocks the key for
  60 s (`AgentKeyManager.UNLOCK_WINDOW_MS`); "Check all hosts" asks once. Single checks ask once per window too.
- **Q2 → password.** Phones that cannot make a biometric-bound Keystore key (below Android 13, or no strong
  biometric) keep the Ed25519 key sealed under a user password (min. 10 characters, PBKDF2-SHA256 + AES-GCM) and
  enter it per check session. No unprotected fallback exists. There is no password recovery: re-onboard.
