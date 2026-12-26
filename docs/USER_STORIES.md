# Stackward — User Stories & Acceptance Criteria

> **Historical.** These stories predate the 2026-11-12 narrowing to a read-only health check. Epics about actions, the model, Proxmox, polling and notifications describe removed code. The v1 acceptance criteria live in [ACCEPTANCE.md](ACCEPTANCE.md); where this file disagrees with the PRD, the PRD wins.

Per-story criteria. High-level outcomes live in
[PRD.md §6](../PRD.md#6-key-user-stories-v1-acceptance). **The authoritative
definition of "done" — scenarios, measurable pass criteria, the sign-off log and
the v1 release gate — is [ACCEPTANCE.md](ACCEPTANCE.md).** The ✅ marks below mean
*built*, not *verified on a device*.

**Status key:** ✅ implemented · ⚠️ partial / scaffold · ❌ not yet · 🔮 v1.1 stretch

> **2026-10-23:** [PRD](../PRD.md) was revised (decisions D1–D4) and is ahead
> of the code in places — see [PRD §11](../PRD.md#11-spec-ahead-of-code-status-as-of-2026-11-20).
> Status marks here describe what the **code does today**; stories whose
> feature the PRD now removes are labelled *to be removed*, and new stories
> for the not-yet-built parts (G3, G4) are marked ❌.
>
> **2026-12-22:** Epic L records the software inventory and CVE scan
> ([PRD §5.5](../PRD.md#55-software-inventory-and-cve-scan), D13). It is built,
> including the screens, but not verified on a device. See
> [ACCEPTANCE.md](ACCEPTANCE.md) `CVE-*`. INV-2b and FAIL-5 passed on a device
> (2026-12-08, build 29).

Epics G–J below are the current primary flow (Lookout: dashboard, check.sh,
risk-gated actions). Epics A–F describe the pre-pivot log/Gemma subsystem —
still functional and reachable from the dashboard's toolbar, but no longer
the app's front door. Onboarding (Epic A) is shared by both.

---

## Epic G — Dashboard & multi-host

### G1 — Dashboard glance

**Story:** As a user, I open the app and see all my configured hosts at
once, colored by their worst current issue severity, without picking one
host first.

| AC | Status |
|----|--------|
| Dashboard lists every configured `ServerProfile` | ✅ |
| Each row colored by worst issue severity from its last check (green = clean, red = critical) | ✅ |
| Each row shows how long ago it was last checked | ✅ |
| Tap a host to see its issues + suggestions | ✅ |
| "+" adds another host via the existing onboarding wizard | ✅ |

**Phase:** [Phase C](PHASES.md#phase-c--dashboard--per-host-polling)

---

### G2 — Host detail

**Story:** As a user, tapping a host shows me exactly what's wrong and what
I can do about it.

| AC | Status |
|----|--------|
| Issues list: type, severity, message | ✅ |
| Suggestions list: reason + Apply button per suggestion | ✅ |
| "Check now" re-runs check.sh on demand | ✅ |
| Last-checked timestamp shown | ✅ |

**Phase:** [Phase C](PHASES.md#phase-c--dashboard--per-host-polling)

---

### G3 — Onboarding installs check.sh (PRD D2)

**Story:** As a user, after connecting a host through the app's wizard I can
run a check immediately — I don't have to run an admin script as root first.

| AC | Status |
|----|--------|
| Onboarding installs `~/.stackward/check.sh` as the SSH user (no root needed) | ✅ |
| The app refreshes the installed copy when its bundled version is newer | ✅ |
| `verify_check_sh_sync.sh` also covers the app's bundled copy | ✅ |
| First check on a freshly onboarded host succeeds without the admin script | ✅ (built; ONB-1 not device-verified) |

**PRD reference:** [§5.1 Delivery](../PRD.md#51-the-check-script-stackwardchecksh), gap G3.

---

### G4 — Every check needs me present (PRD invariant 2 / D1)

**Story:** As a user, no SSH session opens to my hosts unless I'm in the app
and have confirmed with biometric — nothing connects while my phone is locked
or in my pocket.

| AC | Status |
|----|--------|
| Each check/action session is preceded by a biometric confirmation | ✅ (INV-2b and FAIL-5 passed on a device 2026-12-08, build 29) |
| No scheduled/background code opens SSH sessions | ✅ (workers removed; old jobs cancelled once on upgrade) |
| Devices that can't make a biometric-bound key are refused or clearly warned | ✅ (password-sealed key, Q2; FAIL-6 untested, not blocking v1) |

**PRD reference:** [§1 invariant 2](../PRD.md#1-summary), gaps G1/G2.

---

## Epic L — Software inventory and CVE scan

Built with JVM unit tests, including the screens (PRD §11 V6, D13). ✅ below means
built; the screens have no automated tests. Inventory, feed download and the CVE
screens have not been verified on a physical device.
Only Debian 10–14 is covered; Proxmox VE reports as Debian, and its `pve-*` /
`proxmox-*` packages and running `*-pve` kernel are not covered. Ubuntu and other
distros are reported as not covered. Ubuntu CVE support (V7) is the first work
after v1.

### L1 — Update a host's inventory

**Story:** As a user, I refresh one host's package list when I choose, separately
from the 10-second health check, so the phone knows what is installed.

| AC | Status |
|----|--------|
| `scripts/inventory.sh` lists dpkg, rpm or apk packages plus OS and kernel, as JSON | ✅ (fixture-tested: `scripts/tests/inventory_sh_test.sh`) |
| The app bundles the same script; `verify_check_sh_sync.sh` fails if the copies drift | ✅ |
| Onboarding installs and refreshes `~/.stackward/inventory.sh` like `check.sh` | ✅ (`InventoryRunnerTest`, `InventoryScriptBundleTest`) |
| Host detail has "Update inventory"; it uses the same biometric SSH rules as a check | ✅ |
| Dashboard has "Update all inventories": one unlock, sequential, separate from the health check, no feed download | ✅ |
| The inventory is stored encrypted per host and is deleted by panic revoke and by removing the host | ✅ (`VulnStoreTest`, `VulnServiceTest`; `removeProvisionedHost` → `forgetHost`) |

**PRD reference:** [§5.5](../PRD.md#55-software-inventory-and-cve-scan), gaps V1, V2, V6.

---

### L2 — Update vulnerability data

**Story:** As a user, I download public Debian, KEV and NVD score files onto the
phone when I choose. The download does not talk to my hosts and does not send my
inventory.

| AC | Status |
|----|--------|
| Feed sync fetches Debian OSV (bulk, then incremental), CISA KEV, and NVD score years | ✅ (`FeedSyncTest`, `VulnServiceTest`) |
| Requests are HTTPS to an allowlisted host, with no query string | ✅ (`HttpsFetcherTest`) |
| Size caps reject oversized downloads and zip bombs | ✅ (`LimitedInputStreamTest`, `OsvZipImporterTest`) |
| Settings (or equivalent) has "Update vulnerability data" and shows feed age | ✅ (Settings and host detail) |
| On a metered network the app names the download size and asks first | ✅ |

**PRD reference:** [§5.5](../PRD.md#55-software-inventory-and-cve-scan), D9, D10, gaps V4, V6.

---

### L3 — See CVEs for a host

**Story:** As a user, I open a host and see every applicable CVE, coloured by
severity, with a fixed version when one exists. Missing or stale data never looks
like "0 CVEs".

| AC | Status |
|----|--------|
| Scanner matches by source package with dpkg version rules; Debian 10–14 only | ✅ (`VulnScannerTest`, `DpkgVersionTest`, `DistroMappingTest`) |
| Proxmox `pve-*` / `proxmox-*` packages and a running `*-pve` kernel are not covered | ✅ (`VulnScannerTest.proxmoxNotCoveredHeuristic`, `kernelCves_onlyForARunningDebianKernel`) |
| Ubuntu and other distros are not covered, never shown as clean | ✅ (`DistroMappingTest.ubuntu_isPlanned`) |
| Severity: NVD Primary, else CNA, else Debian urgency label, else unscored | ✅ (`SeverityTest`; Debian OSV has no CVSS) |
| Missing feed, empty inventory, stale inventory (> 7 days) or stale feed (> 3 days) is a distinct state | ✅ (`VulnScannerTest`, `VulnDisplayTest`) |
| Host detail has a Vulnerabilities section, separate from health issues, with filters | ✅ (`VulnDisplayTest`) |
| The list shows "Fix available" first, then "No fix yet", each by severity; every CVE is still shown | ✅ |
| Dashboard shows CVE counts per band, worst-band colour, KEV marker | ✅ (`VulnDisplayTest`) |
| Dashboard status "Updates needed" when apt reports pending security updates or a critical / KEV CVE has a fix; missing or outdated CVE data keeps the health status and is said on the CVE line | ✅ |
| Advice is text I can copy; the app never runs it | ✅ (`Finding.adviceFor`) |

**PRD reference:** [§5.5 Display](../PRD.md#55-software-inventory-and-cve-scan), D12, D13, gaps V5, V6.

---

### L4 — Remove a host

**Story:** As a user, I remove a host from the phone and its inventory and CVE
findings go with it. The server is unchanged.

| AC | Status |
|----|--------|
| Swipe on the dashboard or delete on host detail removes the host after confirmation | ✅ |
| Removal deletes that host's inventory and CVE findings (`AppContainer.removeProvisionedHost` → `VulnService.forgetHost`) | ✅ |
| The host's SSH key on the server is not revoked by this action | ✅ |

**PRD reference:** [§5.3](../PRD.md#53-identity-credentials-and-setup), [§5.5](../PRD.md#55-software-inventory-and-cve-scan), ACCEPTANCE CVE-12.

---

## Epic H — Risk-gated check.sh suggestions

### H1 — Safe action runs immediately

**Story:** As a user, tapping "Apply" on a safe suggestion (e.g. tail the
journal) runs it immediately, no confirmation needed, and is logged.

| AC | Status |
|----|--------|
| `CheckActionCatalog` classifies the action id as SAFE | ✅ |
| Runs via SSH immediately, no dialog | ✅ |
| Recorded to the audit log | ✅ |

**Phase:** [Phase D](PHASES.md#phase-d--risk-gated-suggestion-execution)

---

### H2 — Risky action requires biometric and actually works

**Story:** As a user, tapping "Apply" on a risky suggestion (e.g. clean up
old logs) shows me the literal command, requires a fresh biometric
confirmation, and then actually succeeds against my host.

| AC | Status |
|----|--------|
| Literal command shown before confirming | ✅ |
| Fresh biometric prompt required | ✅ |
| Runs via a privileged sudoers helper the agent user can actually invoke | ✅ (fixed by `/code-review` — the first version ran an unprivileged command that would always fail) |
| Helper independently re-validates the action id before running anything | ✅ |
| Success/failure recorded to the audit log | ✅ |

**Phase:** [Phase D](PHASES.md#phase-d--risk-gated-suggestion-execution)

**Known gap:** only one action (`cleanup_old_logs`) is currently RISKY;
extending the catalog with more risky actions requires adding both a
catalog entry and a matching case in the `stackward-check-action` sudoers
helper.

---

### H3 — Scary or unrecognized action is manual-only

**Story:** As a user, the app never automates a boundary-changing action
(e.g. disabling SSH password auth) or one it doesn't recognize — it shows me
the exact manual steps instead.

| AC | Status |
|----|--------|
| SCARY actions (e.g. `disable_ssh_password_auth`) show a manual workaround, never execute | ✅ |
| An action id not in the catalog is treated as UNKNOWN — same manual-only treatment | ✅ |

**Phase:** [Phase D](PHASES.md#phase-d--risk-gated-suggestion-execution)

---

### H4 — The phone decides risk, not the host

**Story:** As a user, I'm protected even if check.sh itself is compromised
or buggy and mislabels a dangerous action as safe.

| AC | Status |
|----|--------|
| A suggestion's self-reported `risk` field is never used for gating | ✅ |
| `CheckSuggestionGate` resolves purely from the phone's own `CheckActionCatalog` | ✅ |
| Unit-tested: host claiming "safe" for an unknown or actually-risky action id still gets gated correctly | ✅ (`CheckSuggestionGateTest`) |

**PRD reference:** [§8 risk table](../PRD.md#8-risks--mitigations) — "Check
script is compromised or returns malicious suggestions."

---

## Epic I — Polling & notifications *(removed — PRD D1, gap G1)*

These stories describe behavior that exists in the code but that the revised
product no longer allows: background checks open SSH sessions with the user
absent. Once G1 lands, delete this epic (keeping I3's panic-revoke guarantee,
which shrinks to "wipes everything local") and mark the dogfood items below
as N/A.

### I1 — Per-host polling

**Story:** As a user, I choose per host whether it's checked only when I
tap, or automatically every 4 hours.

| AC | Status |
|----|--------|
| Manual / Auto-4h toggle per host | ✅ |
| Auto mode schedules a `CheckWorker` (WorkManager periodic job) | ✅ |
| Switching back to manual cancels the scheduled job | ✅ |

**Phase:** [Phase C](PHASES.md#phase-c--dashboard--per-host-polling)

---

### I2 — Critical-issue notification

**Story:** As a user with auto-polling enabled, I get notified if a
scheduled background check finds something critical — but not spammed for
routine checks or manual ones.

| AC | Status |
|----|--------|
| Notification fires only when the result contains a CRITICAL-severity issue | ✅ |
| Fires from scheduled `CheckWorker` runs only, not manual "check now" | ✅ |
| Missing `POST_NOTIFICATIONS` permission degrades silently — checks still run | ✅ |
| Permission requested when a host is first switched to Auto-4h | ✅ |

**Phase:** [Phase F](PHASES.md#phase-f--notifications)

---

### I3 — Panic revoke clears check.sh state too

**Story:** As a user hitting the panic-revoke button, I expect *everything*
wiped — including per-host check.sh results and any scheduled background
polling, not just credentials.

| AC | Status |
|----|--------|
| Every host's `CheckResultStore` entry cleared | ✅ (fixed by `/code-review` — previously left behind) |
| Every host's scheduled `CheckWorker` job cancelled | ✅ (fixed by `/code-review` — previously kept firing indefinitely) |
| Existing credential/profile/audit wipe still happens | ✅ |

**Phase:** [Phase F](PHASES.md#phase-f--notifications)

---

## Epic J — Optional on-device summary

### J1 — Summarize a host's issues

**Story:** As a user with a Gemma model imported, I can get a plain-English
summary of a host's current issues and suggestions.

| AC | Status |
|----|--------|
| "Summarize with Gemma" button on host detail | ✅ |
| Reuses the existing `LogSummarizer` pipeline unchanged | ✅ |
| Ignores model-proposed actions — text summary only, no new execution path | ✅ (deliberate) |

**Phase:** [Phase E](PHASES.md#phase-e--optional-gemma-summary)

---

### J2 — Graceful degradation without a model

**Story:** As a user without a model imported, the app still shows me
everything useful — it just doesn't offer a natural-language summary.

| AC | Status |
|----|--------|
| No model imported → explains why, structured list still fully visible | ✅ |
| Inference failure → shows the error, same degradation | ✅ |
| Stale summary cleared when the host is re-checked (never shows a summary for results no longer on screen) | ✅ |

**Phase:** [Phase E](PHASES.md#phase-e--optional-gemma-summary)

---

## Legacy: Log/Gemma Subsystem Stories

Pre-dates the Lookout pivot. Onboarding (Epic A) is shared with the
dashboard's "add host" flow; Epics B–F describe the Logs-screen-only path,
still functional but no longer primary.

### Epic A — Onboarding & identity (shared)

| Story | AC | Status |
|-------|-----|--------|
| A1 — Prep guidance | Prep screen shows `sudo adduser stackward-agent`; app doesn't create the OS user itself | ✅ |
| A2 — Password login + key install | Device public key lands in `authorized_keys`; bootstrap password (or private key) wiped after | ✅ |
| A3 — Elevated account acknowledgment | Root/passwordless-sudo detected; UI blocks until acknowledged; noted in audit trail | ✅ |
| A4 — Jump-host connect | Jump host fields in onboarding; per-hop TOFU; bastion never saved as a monitored profile | ✅ |
| A5 — Proxmox token import | Token stored in Keystore with biometric gate; admin runs `bootstrap_proxmox.sh` out-of-band | ✅ |
| A6 — Host-type auto-detection | Probe distinguishes proxmox/docker/linux; manual override in Settings | ⚠️ (auto-detect done, override ❌) |

### Epic B — Legacy monitoring & digests

| Story | AC | Status |
|-------|-----|--------|
| B1 — Hourly background fetch | WorkManager fetches journal/Docker/Proxmox hourly; heuristic anomaly flags | ✅ (shipped; to be removed with the other background SSH — G1) |
| B2 — Digest visible in app | Digest tab shows last fetch time + content | ✅ |
| B3 — Push notification on anomalies | Notification when heuristic flags fire | 🔮 (dropped — notifications need background SSH, ruled out by PRD D1) |
| B4 — Reconnect / backoff | SSH retry + WorkManager backoff on failure | ✅ |

### Epic C — Legacy AI-assisted investigation

| Story | AC | Status |
|-------|-----|--------|
| C1 — Import Gemma model | User import flow; E2B/E4B auto-select by device RAM | ✅ |
| C2 — Summarize loaded logs | Summarize button; degrades to raw logs with no model | ✅ |
| C3 — Natural-language question | Question field feeds `summarizeCurrentLogs(userQuestion)` | ✅ |
| C4 — Container health context | `docker inspect` health/status included when available | ✅ |

### Epic D — Legacy permission engine

| Story | AC | Status |
|-------|-----|--------|
| D1 — Routine read-only execution | Auto-executes, logged | ✅ |
| D2 — One-timer confirmation + biometric | Literal command shown; biometric required; `stackward-onetimer` helper | ✅ |
| D3 — Boundary-change draft-only | Never auto-executed; draft diff shown | ✅ |
| D4 — Proxmox power actions | Classified One-timer; config/allocation blocked | ✅ |
| D5 — Capability pack | v1 is Monitor-only — see `CapabilityPack.kt`; broader packs deferred, replaced in spirit by Epic H's risk-based gate for the Lookout flow | ✅ (narrowed, not removed) |

### Epic E — Security & recovery (shared)

| Story | AC | Status |
|-------|-----|--------|
| E1 — Panic revoke (in-app) | Biometric-gated; wipes credentials, profiles, **and now check.sh state** (Epic I3) | ✅ |
| E2 — Lost-phone admin revoke | Documented admin procedure via `stackward-panic-revoke` | ✅ |
| E3 — Key rotation | Push new key, verify, revoke old marker | ✅ |
| E4 — Audit log export | JSON export from Settings | ✅ |
| E5 — Tier 1 rule review reminder | 30-day reminder; sync from server sudoers snapshot | ✅ |
| E6 — Host key change recovery | TOFU rejects changed keys; user-facing re-pin flow | ⚠️ (reject ✅, re-pin UI ❌) |

### Epic F — Legacy settings & policy

| Story | AC | Status |
|-------|-----|--------|
| F1 — Capability pack selector | See D5 | ✅ (Monitor-only) |
| F2 — Elevated-identity ack in audit | Recorded at onboarding | ✅ |
| F3 — Docker log ACL default | File ACL by default; docker-group opt-in toggle | ⚠️ (ACL ✅, in-app toggle ❌) |

---

## Identity naming (canonical)

| Context | Canonical name |
|---------|----------------|
| Linux SSH user | `stackward-agent` |
| Proxmox API user | `stackward-agent@pve` |
| Proxmox custom role | `stackward-agent` |
| API token name | `stackward` → `stackward-agent@pve!stackward` |
| Sudoers file | `/etc/sudoers.d/stackward-agent` |
| SSH key comment | `stackward-agent-ssh` |
| RISKY check.sh suggestion helper | `/usr/local/sbin/stackward-check-action` |
| Legacy Tier 2 helper | `/usr/local/sbin/stackward-onetimer` |

Legacy `gemma-agent` references have been removed; use the canonical names above.

---

## Dogfood exit checklist

Superseded by the v1 release gate in [ACCEPTANCE.md §10](ACCEPTANCE.md#10-v1-release-gate). The
earlier checklist listed actions, the Gemma summary, Proxmox and the legacy Logs screen, all removed
in v1 (PRD D5–D8). Record device runs in the ACCEPTANCE sign-off log.

**Stretch (v1.1):** A6 host-type override, E6 re-pin UI (ACCEPTANCE ONB-6), F3 docker-group in-app
toggle.

---

## Future epic (out of v1 scope)

**K — Multi-host profiles at scale:** the dashboard handles a homelab's worth
of hosts (5–20); nothing has been tested or tuned for substantially larger
fleets.
