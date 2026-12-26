# Threat model

Scope: Stackward v1 as defined in [PRD.md](../PRD.md): an Android app that, after a
biometric confirmation, opens SSH to the user's own Linux hosts, runs `~/.stackward/check.sh`
and shows the result. Read-only; no model; no background activity. The software inventory
and CVE scan ([PRD §5.5](../PRD.md#55-software-inventory-and-cve-scan), D9–D13) add a
second host script, an encrypted inventory on the phone, and bulk HTTPS downloads of
public vulnerability data. Written 2026-11-13 against the code on `main`; inventory and
feed rows added 2026-12-22. The review pass at the bottom is a first pass, not an audit.
The inventory/CVE screens are built but not verified on a device. INV-2b and FAIL-5
(biometric before SSH, and cancel) passed on a device on 2026-12-08 (build 29).

## Assets

| Asset | Where it lives | Why it matters |
|---|---|---|
| Device SSH key (Ed25519) | Android Keystore on API 33+; on API 28–32 or without enrolled strong biometrics, a software key in `EncryptedSharedPreferences` (`crypto/AgentKeyManager.kt`) | Grants a shell as the agent user on every host |
| Host access | The agent user's `authorized_keys` on each host | Read access to journal, Docker, process state |
| Pinned host keys | `HostKeyPinStore` (encrypted prefs) | Detects MITM on later connects |
| Last check results, last failures | `CheckResultStore` (encrypted prefs) | Reveals the hosts' state and names |
| Per-host software inventory and CVE findings | `VulnStore` files under `noBackupFilesDir/vuln`, AES-256-GCM with a Keystore key that is not bound to biometric | A map of each host's attack surface: packages, versions, kernel, hostname |
| Local vulnerability feed database | `SqliteFeedStore` (`stackward_feeds.db`), unencrypted | Public data. Confidentiality is not required; integrity is: a tampered feed can hide or invent CVEs |
| Audit log | `AuditLogRepository` (encrypted prefs, last 200 entries) | Records rotations, revokes, elevation acknowledgments |
| One-time setup password / pasted key | `SessionSecretVault` (memory only) | Full login to a host during onboarding |

## Actors and trust boundaries

- **The user** holding an unlocked phone: trusted.
- **A person with the phone** (lost, stolen, borrowed, unlocked): partly trusted by the OS, not by us.
- **A monitored host**: trusted to be *yours*, **not** trusted for what it prints. It controls `check.sh` output and every log line.
- **A jump host**: relays bytes; must not be able to impersonate inner hosts.
- **A network attacker** on the path to a host or jump host, or on the path to a feed server.
- **Feed servers** (`storage.googleapis.com`, `www.cisa.gov`, `nvd.nist.gov`): trusted
  for TLS to those names; **not** trusted for the bytes they return. OSV is unsigned.
- **Other apps** on the phone and anyone who can read an unencrypted backup or a rooted filesystem.
- **The build and release chain** (GitHub Actions, dependencies, the signing key).

## Threats

Status: **Mitigated** = enforced in code with a test or a directly checkable property; **Partly** = mitigated with a stated gap; **Open** = not mitigated, tracked.

| # | Threat | Mitigation and where enforced | Proof | Status / residual risk |
|---|---|---|---|---|
| T1 | A compromised or buggy host makes the phone run something (fake "advice", unknown JSON fields) | The app has no code path that executes host-supplied text. `advice` is rendered in a `SelectionContainer` for a human; legacy `suggestions[]` is ignored by `CheckScriptParser`. The catalog, Apply UI and sudo helpers are deleted (#117, #118, #126). | `CheckScriptParserTest.parse_ignoresLegacySuggestions`; `grep -rn sudo app/src/main` shows only onboarding text | **Mitigated** |
| T2 | The host lies about its own health ("no issues" while broken) | Cannot be prevented from the phone. `coverage` makes *blindness* visible (denied / absent / unknown); failures and staleness are shown, not hidden (#90). | `CheckModelsTest` (coverage gaps), `HostHealthTest`, `check_sh_test.sh` coverage cases | **Partly**: a fully compromised host can report anything |
| T3 | Prompt injection through log text | There is no model (PRD D7); log text is shown only through Compose `Text`, never interpreted as markup or commands. | Code removed in #117 | **Mitigated** by absence |
| T4 | MITM on the first connection (trust on first use) | Fingerprint pinned on first use; a changed key fails closed and keeps the old pin; pins are per host:port and per jump-host hop. | `TofuHostKeyVerifierTest` | **Partly**: the first connect is unauthenticated; the user has to compare the fingerprint out of band if the network is hostile |
| T5 | Compromised jump host impersonates inner hosts | Inner host key is pinned separately from the jump host's; both are verified (`SshConnectionManager.connectViaJumpHost`). | No dedicated test (needs a fake SSH server) | **Partly** |
| T6 | Stolen or borrowed phone is used to reach hosts | Keystore key needs a strong biometric within the last 60 s and is invalidated by biometric re-enrollment (API 33+); phones without that keep the key sealed under a password (PBKDF2 + AES-GCM). `BiometricGate` fails closed. Panic revoke wipes local state and empties the agent's `authorized_keys`; an admin can do the same from the host (`docs/INSTALL.md`). Removing a host from the phone does not revoke the key on the server. | `PasswordKeyCryptoTest`, `AppUnlockTest`; INV-2b and FAIL-5 passed on a device 2026-12-08 (build 29); FAIL-6 (password-sealed key) not run | **Partly**: a 60 s window after a legitimate unlock; the password key is only as strong as the password |
| T7 | Setup password leaks | Held only in `SessionSecretVault` (AES key ephemeral, memory only), wiped after key install whether setup succeeds or fails; never written to disk or logs. | `SessionSecretVaultTest` | **Mitigated** (an attacker who can read process memory is out of scope) |
| T8 | User onboards with root / a sudo-capable account | Elevation is detected at login and requires an explicit acknowledgment that is audit-logged. | `LoginProbeResultTest` (probe parsing) | **Partly**: it is a warning, not a prohibition (PRD §5, "No broad privilege") |
| T9 | Privilege escalation through the app's host-side helpers | None remain: `bootstrap_linux.sh` installs no sudoers rule or `/usr/local/sbin` helper (#126). Rotation/revoke edit the agent's own `authorized_keys`; the command builders quote every value. | `AuthorizedKeysCommandsTest` (runs the commands under `sh`, incl. hostile quoting) | **Mitigated**. Hosts bootstrapped earlier keep unused old helpers until the admin removes them (see #126) |
| T10 | Tampered or outdated `check.sh` on a host | The app installs its bundled copy and replaces it when the host reports an older `version`; three repo copies are CI-compared. Script content travels base64-encoded and is written atomically with mode 700. | `CheckScriptRunnerTest`, `CheckScriptBundleTest`, `verify_check_sh_sync.sh` | **Partly**: a host attacker who can edit `~/.stackward/check.sh` can change its output (see T2); the app does not detect same-version edits |
| T11 | Other apps or backups read stored data | `allowBackup="false"`; check results, pins and the audit log use `EncryptedSharedPreferences` (AES-256) with a Keystore master key. Inventory and findings use `VulnStore` (AES-256-GCM, files under `noBackupFilesDir`). The feed database is public data and is stored unencrypted. The only exported component is the launcher activity. | Manifest; `VulnStoreTest` | **Partly**: a rooted device or an unlocked-phone attacker with debugging access is out of scope; the software key (T6) is as strong as that master key |
| T12 | Audit/result data survives a wipe | `PanicRevokeService.wipeLocalState` clears keys, profiles, pins, health, settings, results, the vulnerability store (`VulnStore.clearAll`) and the audit log. Removing one host calls `AppContainer.removeProvisionedHost` → `VulnService.forgetHost`, which deletes that host's inventory and CVE findings along with its profile and cached checks. | `VulnStoreTest.clearRemovesOneHostAndClearAllDestroysTheKey`; panic-revoke wiring not tested (needs Context) | **Partly** |
| T13 | Lock-screen exposure of host state | The app posts no notifications (removed in #119). | Manifest has no `POST_NOTIFICATIONS` | **Mitigated** by absence |
| T14 | Malicious update of the app itself | Android only accepts an update signed with the installed app's key. Since #125 the release key is not in the repo and not on GitHub: CI builds unsigned, the maintainer signs locally (`scripts/sign_release.sh`), and the release script refuses debug-signed builds. | `scripts/sign_release.sh` verifies the signature | **Mitigated**; the key's secrecy rests on the maintainer's machine and backup |
| T15 | Compromised dependency or CI action | Dependabot PRs, CodeQL, shellcheck, `submit-gradle` dependency graph. Dependency versions are pinned in Gradle; Actions are referenced by tag, not by commit SHA. | CI | **Partly**: not reviewed in depth |
| T16 | Model download tampering | There is no model. | Code removed in #117 | **Mitigated** by absence |
| T17 | Inventory or findings leak from a lost or stolen phone | Files are AES-256-GCM in app-private storage; `allowBackup="false"`; panic revoke destroys the store key; removing a host deletes that host's inventory and findings. The store key is **not** bound to biometric (T22). The phone's lock screen and app-private storage are the remaining gates; there is no separate app-wide unlock in the current UI. | `VulnStoreTest`; Keystore path and a lost-phone drill not yet verified on a device | **Partly**: anyone who can run the app on an unlocked phone can decrypt the inventory |
| T18 | Feed requests leak the inventory | Only whole public files are fetched. URLs are fixed, HTTPS, allowlisted, and must not contain a query string (`HttpsFetcher.validateFeedUrl`). Incremental Debian ids come from `modified_id.csv` (the public change list), not from installed packages. A feed server can still learn the client IP, that the client is `Stackward` (`User-Agent`), which NVD yearly files are fetched, and which changed Debian entries are fetched. The changed-entry list is the same for every user with the same cursor. The NVD years are derived from matched CVEs and are a weak signal about what the user runs. Fetching Debian at all shows that this client has a supported Debian inventory. Feed sync runs only when the user taps "Update vulnerability data". | `HttpsFetcherTest.rejectsNonHttpsAndNonAllowlistedHosts_withoutConnecting`; `FeedSyncTest.incremental_fetchesOnlyChangedDebianIds`; network audit not yet run | **Partly** |
| T19 | Tampered feed hides or invents CVEs | HTTPS only, exact host allowlist, redirects only to the same allowlist, default certificate checks. Schema checks in the parsers. Feeds are never executed. OSV is unsigned; integrity rests on TLS (accepted for v1, PRD §5.5 / §8). | `HttpsFetcherTest`; signature verification does not exist | **Partly**: a compromised feed host or a TLS intercept the device trusts can poison the local database |
| T20 | Zip or gzip bomb, or an oversized download, fills storage or memory | Download bytes are capped (`LimitedInputStream`). The OSV zip importer caps uncompressed bytes per entry, total uncompressed bytes, and entry count, counting bytes actually read. NVD gzip is capped on download size (80 MiB) and on expanded size (2 GiB); it is parsed as a stream, not held in memory. | `LimitedInputStreamTest.throwsOnceMoreThanMaxBytesAreRead`; `OsvZipImporterTest.bombEntry_exceedingUncompressedCap_throws`, `totalUncompressedCap_countsBytesRead`, `entryCountCap_aborts`; `FeedSyncTest.nvd_gzipExpandingBeyondTheCap_failsAndIsFetchedAgainNextTime` | **Mitigated** |
| T21 | Malicious text in a host inventory or a feed is executed | Inventory JSON and feed records are parsed into data. Finding `advice` is a string built on the phone (`Finding.adviceFor`). There is no code path that runs host- or feed-supplied text. The screens show findings as plain Compose text. | Review of `vuln/`; `InventoryParserTest.parse_rejectsMalformedJson`; display path not yet verified on a device | **Mostly** |
| T22 | Store key is not bound to biometric | Deliberate trade-off ([PRD §5.5](../PRD.md#55-software-inventory-and-cve-scan)): a re-scan after a feed update needs no SSH and no fingerprint. `KeystoreBlobCipher` sets `setUserAuthenticationRequired(false)`. SSH signing remains biometric-bound (T6); INV-2b passed on a device 2026-12-08 (build 29). The store-key path itself is not device-verified. | Code; store key not verified on a device | **Partly**: accepted residual risk |
| T23 | False "all clear" from missing, stale or incomplete vulnerability data | Scanner statuses `UNSUPPORTED_DISTRO`, `NO_FEED`, `NO_PACKAGES` return empty findings, not a clean bill. `NO_FEED` also covers a Debian release that is not in the local feed. Notices: inventory older than 7 days, feed older than 3 days, Debian import incomplete, kernel not covered. Ubuntu and other distros are unsupported. Proxmox `pve-*` / `proxmox-*` (and a few Docker names) are listed as not covered. A running Proxmox kernel (`kernel.release` contains `pve`) or a host with no `linux-image-*` package is not scanned for kernel CVEs. Age notices are recomputed when a stored result is opened, and the dashboard line says when data is incomplete or outdated. Missing or outdated CVE data does not change the health status. | `VulnScannerTest.unsupportedDistros_ubuntuRaspbianArchSid`, `noFeed_whenLastSyncMissing`, `releaseMissingFromFeed_isNoFeed_notZeroCves`, `noPackages_whenCoverageDenied`, `feedIncomplete_stillScans`, `feedStaleAndInventoryStale_boundaries`, `proxmoxNotCoveredHeuristic`, `kernelCves_onlyForARunningDebianKernel` | **Partly**: the logic is tested; the screens are not verified on a device |

## Not in scope for v1

Hosts you do not control; a malicious operator of your own phone's OS; an attacker who already has root on
the monitored host (they own the data anyway); denial of service against the phone or a host.

## First review pass (2026-11-13)

Read: `AgentKeyManager`, `SecurePrefs`, `SessionSecretVault`, `TofuHostKeyVerifier`, the
`bootstrap_linux.sh` helpers, `KeyRotationService`, `PanicRevokeService`, the release script and
workflow headers, the manifest.

Findings filed:

- **#124** (fixed in #126): rotation and panic revoke relied on sudo helpers that contradicted PRD invariant 4 and hard-coded the user name.
- **#125** (fixed): release APKs were signed with a committed keystore (T14); the key is kept only on the maintainer's machine (CI builds unsigned).
- **#85 / #95** (already open): per-use biometric signing may never prompt on Android 13+, and the silent software-key fallback (T6).

Not yet reviewed: `SshConnectionManager` authentication and retry paths in depth (it retries a failed command
up to three times, which also repeats a failing authentication), the release workflow's secret handling,
and an on-device test of the remaining biometric claims (FAIL-6, password-sealed key).
INV-2b and FAIL-5 were later run on a device (2026-12-08, build 29; ACCEPTANCE sign-off log).
Mitigation rows that say "Not tested" should get an instrumented test once a device is available.
