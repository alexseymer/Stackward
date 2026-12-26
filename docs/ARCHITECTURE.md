# Stackward — System Architecture

> Describes what the code does **today** (after the read-only narrowing of 2026-11-12, PRD D5–D8,
> and the inventory + CVE scan work of 2026-12, PRD §5.5 / D9–D13).
> [PRD.md](../PRD.md) is the spec; [THREAT_MODEL.md](THREAT_MODEL.md) covers what can go wrong.
> Earlier designs (tiered permission engine, on-device Gemma, Proxmox API, risk-gated actions,
> background polling) were removed; see [PHASES.md](PHASES.md) for that history.
> The CVE scan is built with JVM unit tests; inventory, feed download and the CVE screens
> have not run on a physical device. INV-2b and FAIL-5 passed on a device (2026-12-08, build 29).

## Overview

One Android module (`:app`, package `dev.stackward`). The phone opens an SSH session to a host,
runs `bash ~/.stackward/check.sh`, parses its JSON and shows the result. A second script,
`~/.stackward/inventory.sh`, lists installed packages for the offline CVE scan; it runs on "Update inventory" or "Update all inventories". Nothing else is run on a host except the app's own onboarding and
key-management steps. Public vulnerability feeds are fetched over HTTPS from a fixed host
list; those requests carry no package, version or hostname. Feed sync runs only on
"Update vulnerability data". "Update all inventories" does not download feeds.

```
 phone                                                         host (your own)
┌──────────────────────────────────────────────┐             ┌────────────────────┐
│ Compose UI ── ViewModels ── AppContainer     │             │ stackward-agent    │
│   Dashboard · HostDetail · Onboarding ·      │             │  ~/.ssh/authorized │
│   Settings                                   │   SSH       │  ~/.stackward/     │
│        │                                     │ (key from   │    check.sh        │
│  check/ ── runner, parser, store, health     │  Keystore,  │    inventory.sh    │
│        │                                     │  TOFU-pinned│  (read-only)       │
│  connection/ ── SSHJ, jump host, knock ──────┼────────────▶│                    │
│        │                                     │  host keys) │                    │
│  vuln/ ── inventory, store, feed, scan       │             └────────────────────┘
│  crypto/ · security/ · permissions/(audit)   │
└───────────────┬──────────────────────────────┘
                │ HTTPS (public bulk files only)
                ▼
     storage.googleapis.com · www.cisa.gov · nvd.nist.gov
```

Onboarding installs both scripts. A failed `inventory.sh` install is a note, not an onboarding
failure; "Update inventory" installs or refreshes the script when it is missing or outdated.

## Packages

| Package | Responsibility |
|---|---|
| `ui/` | `AppNavigation` (Onboarding → Dashboard → HostDetail / Settings), screens and ViewModels. All text comes from `res/values{,-de}/strings.xml`. |
| `di/AppContainer` | Manual dependency wiring; one instance, held by `StackwardApplication`. `removeProvisionedHost` deletes a host from the phone (profile, pins, cached checks, inventory and CVE findings) and calls `VulnService.forgetHost`. |
| `check/` | `CheckScriptRunner` (run, and install/refresh the script), `CheckScriptBundle` (the APK's `assets/check.sh`, version header, install command), `CheckScriptParser` + `CheckModels` (JSON ⇄ model, `coverage`, `advice`, `system.updates_security`), `CheckResultStore` (last result and last failure per host), `HostHealthMapper` (unreachable / never checked / stale / issues / updates needed / clean), `LegacyBackgroundCleanup` (one-time cancel of jobs from old builds). |
| `connection/` | `SshConnectionManager` (SSHJ; direct or via jump host; retry with backoff), `TofuHostKeyVerifier` + `HostKeyPinStore` (trust on first use, fail closed on change), `AgentSshKeyProvider` (signs with the Keystore/software key), `ConnectionHealthRepository`. |
| `onboarding/` | `OnboardingFlow` (login probe → key install → key login verified → check.sh install → profile saved), `PortKnocker`, `ServerProfileRepository`. |
| `crypto/` | `AgentKeyManager` (Ed25519; Keystore on API 33+, encrypted software key otherwise), `SecurePrefs` (EncryptedSharedPreferences), `SessionSecretVault` (one-time password/PEM, memory only), `OpenSshPublicKeyEncoder`. |
| `security/` | `KeyRotationService`, `PanicRevokeService` (also wipes `VulnStore`), `AuthorizedKeysCommands` (host-side commands besides `check.sh`; they edit the agent's own `authorized_keys`, no sudo), `SecuritySettingsRepository`. |
| `permissions/` | `AuditLogRepository` (last 200 entries: rotations, revokes, elevation acknowledgments). Historical package name. |
| `vuln/` | Software inventory and CVE scan ([PRD §5.5](../PRD.md#55-software-inventory-and-cve-scan)). Root of the package: `DpkgVersion`, `RpmVersion`, `ApkVersion`, `VersionScheme`. Subpackages below. `VulnService` connects them to the screens: it updates one inventory, updates every inventory in turn, or downloads feeds and rescans every host, one feed run at a time, and saves nothing for a host that was wiped meanwhile. `forgetHost` deletes one host's inventory and findings. `VulnDisplay` holds the filter, fix-first grouping and dashboard-summary logic. |
| `vuln/inventory/` | `Inventory` model and `InventoryParser` (JSON from `inventory.sh`). |
| `vuln/store/` | `VulnStore` (one AES-256-GCM file per host for inventory and findings, under `noBackupFilesDir/vuln`), `KeystoreBlobCipher` (Keystore AES key, **not** bound to biometric). |
| `vuln/feed/` | `FeedSync` (Debian OSV bulk + incremental, CISA KEV, NVD yearly score files + `modified`), `HttpsFetcher` (HTTPS, host allowlist, no query strings, `User-Agent: Stackward`), parsers, size caps, `SqliteFeedStore` (unencrypted public data in `stackward_feeds.db`). |
| `vuln/severity/` | `SeverityResolver` (distro CVSS → NVD Primary → CNA → distro label → unscored) and CVSS bands. |
| `vuln/scan/` | `DistroMapping` (Debian 10–14 → `Debian:N`; everything else unsupported), `VulnScanner` (pure offline match), `ScanResult` / `Finding`, `FindingsJson`. |

## Flows

### Check (the main path)

1. User taps *Check now* / *Check all hosts* (biometric prompt; INV-2b and FAIL-5 passed on a device 2026-12-08, build 29).
2. `CheckScriptRunner.run` executes `bash ~/.stackward/check.sh` over `SshConnectionManager`.
3. Output → `CheckScriptParser` → `CheckResult` (`issues[]` with optional `advice`, `coverage`, `version`).
4. If the script is missing, or its `version` is older than the bundled one, the runner installs the bundled copy
   (base64 over the same SSH session type, temp file + `mv`, mode 700, home directory only) and runs again.
   If installing fails, an older working script's result is still shown; otherwise the error points at `scripts/bootstrap_linux.sh`.
5. Success → `CheckResultStore.save` (clears the stored failure). Failure → `saveFailure`. `HostHealthMapper` turns
   stored data into the row state. Order: unreachable, never checked, stale, other issues, updates needed, clean.
   A failure newer than the last success wins; results older than 24 h are *stale*. "Updates needed" is set when
   `check.sh` reports pending apt security updates, or when a critical or known-exploited CVE has a fix. Missing or
   outdated CVE data keeps the health status; the CVE line on the row says so (also for Ubuntu).

### Onboarding

Login probe (detects root / passwordless sudo → explicit acknowledgment, audit-logged) → optional port knock and jump host →
key install via the one-time password (`SessionSecretVault`, wiped afterwards) → verify key login → TOFU pin → install `check.sh`
→ install `inventory.sh` (a failed inventory install is a note, not an onboarding failure) → save profile. The app never runs `bootstrap_linux.sh`; that script is an optional admin tool (journal/Docker read access).

### Inventory and CVE scan

Flow, matching [PRD §5.5](../PRD.md#55-software-inventory-and-cve-scan):

```
host                         phone
inventory.sh ──SSH──▶  InventoryParser ──▶ VulnStore (encrypted)
                                              │
HTTPS bulk feeds ──▶ FeedSync ──▶ SqliteFeedStore (public)
                                              │
                                              ▼
                                    VulnScanner.scan(inventory, feed)
                                              │
                                              ▼
                                    findings ──▶ VulnStore
```

1. `inventory.sh` prints one JSON document (OS, kernel, package manager, packages with
   source name/version, `coverage`). `InventoryParser` turns it into an `Inventory`.
2. `VulnStore.saveInventory` encrypts it with AES-256-GCM. File names are the SHA-256 of
   the profile id. AAD binds each blob to that id and to the record kind (`inventory` or
   `findings`). Panic revoke calls `VulnStore.clearAll` (files deleted, Keystore key
   destroyed). Removing a host (swipe on the dashboard or delete on host detail) calls
   `AppContainer.removeProvisionedHost`, which deletes the profile and then
   `VulnService.forgetHost` (that host's inventory and CVE findings). The server is not
   changed.
3. `FeedSync.sync` downloads Debian OSV (`Debian/all.zip`, then `modified_id.csv` plus
   `Debian/<id>.json`), CISA KEV, and NVD yearly score files for the CVE-ID years among
   the matches, plus `nvdcve-2.0-modified.json.gz`. Only `DEBIAN-CVE-*` records are
   imported; DSA/DLA entries are skipped. Rows are kept only for the wanted
   `Debian:N` ecosystems. A half-finished Debian import is marked incomplete.
4. `VulnScanner.scan` is offline and deterministic. Unsupported distros, missing
   packages, and a missing feed produce a non-`SCANNED` status with empty findings —
   never "0 CVEs". Stale inventory (> 7 days), stale feed (> 3 days) and an incomplete
   feed are notices. A missing Debian release in the local feed is `NO_FEED`, not
   "0 CVEs". Kernel CVEs are matched only when a `linux-image-*` package is installed
   and `kernel.release` does not contain `pve`; otherwise the scan adds
   `KERNEL_NOT_COVERED`. When a Debian kernel is in scope, matching uses
   `kernel.package_version`. Packages whose names match the Proxmox / Docker
   heuristic are listed as not covered. Withdrawn OSV entries are skipped.
5. Severity: Debian OSV records carry no CVSS, so the resolver uses NVD Primary, then
   CNA, then the Debian urgency label, then unscored.

The screens have "Update inventory" (host detail), "Update all inventories" (dashboard:
one unlock, sequential, no feed download), "Update vulnerability data", a Vulnerabilities
section that lists "Fix available" first and then "No fix yet" (each by severity; every
CVE is still shown), and dashboard counts per band. These screens are not device-verified.

### Key rotation and panic revoke

Rotation: generate a second key, append it with `AuthorizedKeysCommands.pushKey`, verify login with it, remove the old key's line,
switch the active alias. Panic revoke: audit-log export, `revokeAll` (empty `authorized_keys`) on the selected host, then wipe local
keys, profiles, pins, results, the vulnerability store, settings and the audit log even if the server step failed. Both need a biometric confirmation.

### Remove a host

Swipe on the dashboard or delete on host detail asks for confirmation, then `removeProvisionedHost` drops the profile, host pins that no remaining profile uses, cached check results, ignored units, connection health, and (`VulnService.forgetHost`) that host's inventory and CVE findings. It does not SSH to the host and does not remove the agent's key from `authorized_keys`.

## Host side

`scripts/check.sh` is the single source; copies must stay identical (CI: `scripts/verify_check_sh_sync.sh`):
`scripts/check.sh`, the heredoc in `scripts/bootstrap_linux.sh`, and `app/src/main/assets/check.sh`. Bump the
`# stackward-check-version:` header on every change. `scripts/tests/check_sh_test.sh` runs it against stubbed commands.
`scripts/inventory.sh` is the inventory source; the same sync guard compares it with
`app/src/main/assets/inventory.sh`. Bump `# stackward-inventory-version:` on every change.
`scripts/tests/inventory_sh_test.sh` runs it against fixture package tools. CI runs both
fixture suites and the sync guard.
`bootstrap_linux.sh` (admin-run, optional) adds journal and Docker log read access; it installs no sudo rules.

## Invariants and where they are enforced

| Invariant (PRD §1) | Enforced by | Checked by |
|---|---|---|
| Nothing about the infrastructure leaves the device except over SSH; public feeds may be downloaded in bulk (D9) | SSH is the only host channel. Feed URLs are a fixed allowlist, HTTPS only, no query strings (`HttpsFetcher.validateFeedUrl`). Inventory is never put on a request. `allowBackup=false`. Feed sync runs only on "Update vulnerability data". | `HttpsFetcherTest`, `FeedSyncTest.incremental_fetchesOnlyChangedDebianIds`; INV-1 needs a device run |
| No SSH without you present | No scheduler or notification code; `LegacyBackgroundCleanup` | `grep WorkManager` → only the cleanup; INV-2 on device |
| Read-only | Host text is only displayed; no executor besides the fixed commands. Finding `advice` is a string built on the phone. | `CheckScriptParserTest`, `AuthorizedKeysCommandsTest`, review |
| No elevated privileges | No sudo in app commands; no sudoers rules from the bootstrap. `inventory.sh` uses no sudo. | `grep sudo app/src/main` |
| Changed host key fails closed | `TofuHostKeyVerifier` | `TofuHostKeyVerifierTest` |
| Unknown distro is not scanned as clean | `DistroMapping` returns unsupported; scanner status `UNSUPPORTED_DISTRO` | `DistroMappingTest`, `VulnScannerTest.unsupportedDistros_ubuntuRaspbianArchSid` |
| Missing feed or inventory is not "0 CVEs" | Scanner statuses `NO_FEED`, `NO_PACKAGES`; notices for stale/incomplete data | `VulnScannerTest.noFeed_whenLastSyncMissing`, `noPackages_whenCoverageDenied`, `feedStaleAndInventoryStale_boundaries` |
| Feed downloads cannot grow without bound | Download caps in `LimitedInputStream`; zip uncompressed/entry caps in `OsvZipImporter` | `LimitedInputStreamTest`, `OsvZipImporterTest` |
| Inventory at rest is encrypted and bound to the host | `VulnStore` AES-GCM + AAD; files under `noBackupFilesDir` | `VulnStoreTest` (JVM stand-in cipher; Keystore itself is not on the JVM) |

## Build and CI

Gradle (`:app`), Kotlin + Compose, JDK 17, `compileSdk 37`, `minSdk 28`. CI: unit tests, lint, assemble, shellcheck, check.sh and
inventory.sh fixture tests, copy-sync guard, UI-string guard, CodeQL. Release APKs come from `scripts/release_apk.sh` / the Release APK workflow.
