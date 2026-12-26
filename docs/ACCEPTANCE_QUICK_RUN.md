# Acceptance — Schnelldurchlauf (Pixel, eine Sitzung)

Ziel: Nach einem Dogfood-Build die **kritischsten v1-Szenarien** in ~30–45 Minuten auf deinem echten Phone +
mindestens einem Linux-Host prüfen und im [Sign-off-Log](ACCEPTANCE.md#9-sign-off-log) eintragen.

Vollständige Kriterien: [ACCEPTANCE.md](ACCEPTANCE.md). **INV-2b / FAIL-5** sind am 2026-12-08 (Build 29) auf dem Gerät durchgelaufen (Sign-off-Log). Block E ist der erste CVE-Lauf mit einem Debug-APK; der zählt **nicht** fürs Sign-off.

---

## Vorbereitung (5 Min.)

| Was | Wie |
|-----|-----|
| **Build** | Aktueller CI-Lauf: **`v0.5.30-dogfood`** (versionCode 30, `check.sh` v4, Systemkarte + Briefing). Nach CI: `scripts/sign_release.sh 48133719007` (oder neuesten Run) mit Key in `~/.stackward-release/`, dann GitHub-Release installieren. |
| **Install** | `adb devices` → Phone verbunden (USB oder Wireless). `adb install -r app-dogfood.apk` ([INSTALL.md](INSTALL.md) — nicht Chrome-Sideload). |
| **Host** | Ein Host, den du schon in Stackward hast **oder** frische VM (Host A) für ONB-1 optional. |
| **Beobachtung** | Optional zweites Gerät/Laptop: `ssh` auf den Host, `sudo tail -f /var/log/auth.log` (oder `journalctl -u ssh -f`) während der Checks. |
| **Logcat** | Terminal: `adb logcat -s SshConnectionManager AgentKeyManager BiometricGate AppUnlock` (Tags ggf. anpassen nach erstem Lauf). |

**Phone notieren:** Modell, Android-Version, Strong Biometric eingeschaltet.

---

## Block A — Biometrie & SSH (#85, INV-2b, FAIL-5, CHK-3) · ~15 Min.

Dieser Block entscheidet, ob der Kernpfad funktioniert.

### A1 — „Check now“ mit Biometrie

1. App öffnen → einen Host wählen → **Check now** tippen.
2. **Erwartung:** Strong-Biometric-Prompt **bevor** SSH verbindet (Fingerprint/Gesicht).
3. Bestätigen → Ergebnis erscheint (Issues oder „keine“ + Zeitstempel).

**Pass:** Prompt kam; nach Bestätigung Check ok; in `auth.log` **ein** neuer Login von `stackward-agent` (Zeit passt).

**Fail:** Kein Prompt und Check schlägt fehl → [#85](https://github.com/alexseymer/Stackward/issues/85) reproduziert; Logcat + Screenshot in Issue.

### A2 — Prompt abbrechen (FAIL-5)

1. Erneut **Check now** (ggf. 60 s Unlock-Fenster abwarten, falls schon genutzt).
2. Biometrie **abbrechen**.

**Pass:** Kein neuer SSH-Login in `auth.log`; UI zeigt klare Meldung; App bleibt bedienbar.

### A3 — 60-Sekunden-Fenster (INV-2b, Q1)

1. Check mit Biometrie starten → erfolgreich.
2. **Innerhalb von 60 s** denselben oder anderen Host checken.

**Pass:** Zweiter Check **ohne** zweiten Prompt (oder nur ein Prompt für „Check all“ — siehe App-Text).

3. **>60 s warten** → erneut checken.

**Pass:** Neuer Biometrie-Prompt.

### A4 — Latenz (CHK-3, grob)

Stopuhr: Ende Biometrie-Bestätigung → Ergebnis sichtbar auf **LAN-Host**.

**Pass:** Unter **10 s** (ein Lauf reicht für den Quick-Run; 10 Läufe später für formales CHK-3).

**Sign-off:** Zeilen für `INV-2b`, `FAIL-5`, ggf. `CHK-3` in [§9](ACCEPTANCE.md#9-sign-off-log).

---

## Block B — Vertrauenswürdiges Ergebnis · ~10 Min.

### B1 — Gesunder Host (CHK-1)

Check auf einem Host ohne bekannte Probleme.

**Pass:** Grüner/ok-Zustand, „zuletzt geprüft“, **kein** falscher Critical (insb. kein „Unit 0 failed“).

### B2 — Blinde Flecken (CHK-5)

**Worum es geht:** Die App darf nicht so tun, als wäre alles geprüft, wenn `check.sh` z. B. das **Journal**, **Docker** oder **systemd** nicht lesen konnte. Dann muss sichtbar sein, *was fehlt* — nicht nur „Keine Probleme“.

**In der UI (Host-Detail nach einem Check):**

- Abschnitt **„Blinde Flecken“** mit Bullets wie „Journal nicht lesbar“ oder „Docker nicht lesbar“.
- Oder bei voller Abdeckung: kein Issues-Block, aber Text im Sinne von **keine Probleme** *ohne* Hinweis auf blinde Flecken (Dashboard-Zeile ohne „N blinde Flecken“).

**So kannst du es prüfen (ohne extra VM):**

1. Host öffnen, **Check now**, Ergebnis ansehen.
2. Scrolle unter den Issues: Gibt es **„Blinde Flecken“**? → Notieren, was steht.
3. **Skip OK**, wenn alle deine Hosts per Bootstrap voll lesbar sind und die App ehrlich „alles geprüft“ zeigt — CHK-5 braucht dann einmal einen **eingeschränkten** Host (nur App-Onboarding, kein Bootstrap, Agent nicht in Gruppe `docker` / kein Journal), oder du vertraust auf CI-Fixtures (#120) bis du so einen Host hast.

**Pass:** Bei eingeschränktem Host: Liste der nicht lesbaren Quellen; kein irreführendes grünes „alles ok“ ohne diesen Hinweis.

### B3 — Neu in diesem Build (Smoke, kein formales ACCEPTANCE-ID)

- Host-Detail: **Systeminfo-Karte** (OS, Reboot, Updates soweit `check.sh` v4 liefert).
- **Zusammenfassung erstellen** → regelbasierter Text (kein Modell).

**Pass:** Daten plausibel; kein Crash; Host-Titel `user@hostname` mit IP darunter.

Notiz im Sign-off unter „Notes“ (z. B. „UI smoke 0.5.30“).

---

## Block C — Fehlerzustände (kurz) · ~10 Min.

| ID | Aktion | Pass (Kurz) |
|----|--------|-------------|
| **FAIL-1** | Host unreachable (WLAN aus / falsche IP) | Deutlicher „unreachable“, bleibt nach App-Neustart |
| **FAIL-2** | Host >24 h nicht gecheckt (oder Uhr zurückdrehen nur wenn safe) | „Stale“ / Alter sichtbar |
| **INV-3** | Optional: während Check auf Host `ps`/`auditd` | Nur `check.sh` + bekannter Onboarding-Pfad, keine `sudo`-Aktionen aus der App |

---

## Block D — Install & Upgrade (Q-5) · ~5 Min.

Nur wenn du vom **vorherigen Release-APK** (gleicher Signing-Key) kommst.

1. `adb install -r` neues APK über alte Installation.
2. Hosts und letzte Ergebnisse noch da?

**Pass:** Upgrade ohne Datenverlust; App startet.

---

## Block E — Erster CVE-Lauf (Debug-APK, ein Debian-Host) · ~20 Min.

Nur zum Ausprobieren. Ein Debug-Lauf zählt **nicht** fürs Sign-off. Sign-off braucht ein signiertes Dogfood-APK und eine Zeile in [ACCEPTANCE.md §9](ACCEPTANCE.md#9-sign-off-log). Inventar, Feed-Download und CVE-Screens sind damit nicht geräteverifiziert.

Paket `dev.stackward` (Debug) ist eine eigene App neben `dev.stackward.dogfood`. Der Host muss in der Debug-App neu onboarded werden.

1. `adb install -r app-debug.apk`. **Erwartung:** Installation ok; die Dogfood-App bleibt daneben installiert.
2. Debug-App öffnen, denselben Debian-Host neu onboarden (Host, User, einmaliges Passwort oder Key). **Erwartung:** Key und `check.sh` / `inventory.sh` liegen; Setup-Geheimnis ist weg; Host erscheint auf dem Dashboard.
3. **Check now**, Biometrie bestätigen. **Erwartung:** Ergebnis in der Host-Ansicht; Dashboard-Zeile mit Status und „zuletzt geprüft“.
4. Host öffnen → **Update inventory**, Biometrie bestätigen. **Erwartung:** Inventar-Alter sichtbar; der Health-Check läuft dabei nicht.
5. Im WLAN **Update vulnerability data**. Beim ersten Laden etwa 92 MB Debian-Daten plus bis zu 260 MB Score-Dateien. **Erwartung:** Download läuft; danach Feed-Alter bzw. in den Einstellungen „Last update“ / „Letzte Aktualisierung“; kein SSH zum Host für diesen Schritt.
6. Findings auf der Host-Ansicht lesen. **Erwartung:** Abschnitt Vulnerabilities; zuerst „Fix available“, dann „No fix yet“; fehlende oder alte CVE-Daten stehen in der CVE-Zeile, nicht als „0 CVEs“.
7. Zwei oder drei Findings mit Fix auf dem Host mit `apt list --upgradable` vergleichen. **Erwartung:** die genannten Pakete sind dort als upgradable sichtbar (oder der Host ist inzwischen aktualisiert — dann Inventar erneut holen).
8. App beenden und neu starten. **Erwartung:** Findings und „Last update“ / „Letzte Aktualisierung“ sind noch da.
9. Host löschen (Wischen auf dem Dashboard oder Delete in der Host-Ansicht) und bestätigen. **Erwartung:** Host ist weg; nach erneutem Öffnen der App taucht er nicht wieder auf.

**Pass (nur Debug-Notiz, kein Sign-off):** Schritte 1–9 wie oben. Bei Fail: Screenshot und kurze Notiz, keine Sign-off-Zeile.

---

## Nach dem Lauf

1. [ACCEPTANCE.md §9](ACCEPTANCE.md#9-sign-off-log): neue Zeilen (Datum, Scenario-ID, Pass/Fail, Build, Phone, Host, Evidence).
2. Bei **Fail INV-2b:** Issue #85 kommentieren mit Build, Logcat-Ausschnitt, `auth.log`-Zeile.
3. INV-2b und FAIL-5 sind bereits im Sign-off-Log (2026-12-08, Build 29). Einen erneuten Pass nur eintragen, wenn du den Lauf wirklich wiederholt hast. Ein Debug-CVE-Lauf (Block E) kommt nicht ins Sign-off.

---

## v1 Release Gate (Erinnerung)

Für ein formales v1 „done“ brauchst du laut [§10](ACCEPTANCE.md#10-v1-release-gate) auf einem signierten Dogfood-Build: `INV-1` (kurze Capture), `INV-2b`, `INV-3`, `ONB-1`, `ONB-2`, `ONB-4`, `ONB-5`, `CHK-1`, `CHK-2`, `CHK-3`, `CHK-5`, `CVE-1` bis `CVE-9`, `SEC-1`. Alles andere ist ungetestet und blockiert v1 nicht (auch `FAIL-6`). Block E (Debug) zählt nicht.