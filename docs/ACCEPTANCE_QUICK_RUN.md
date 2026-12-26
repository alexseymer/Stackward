# Acceptance — Schnelldurchlauf (Pixel, eine Sitzung)

Ziel: Nach einem Dogfood-Build die **kritischsten v1-Szenarien** in ~30–45 Minuten auf deinem echten Phone +
mindestens einem Linux-Host prüfen und im [Sign-off-Log](ACCEPTANCE.md#9-sign-off-log) eintragen.

Vollständige Kriterien: [ACCEPTANCE.md](ACCEPTANCE.md). Priorität hier: **INV-2b / #85** (Biometrie vor SSH).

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

4. Fall bei etwa 50 Sekunden: neuer Check mit Prompt, dann **bei ~50 s** noch einmal checken (kein Prompt), dann **bei ~90 s** nach dem Prompt erneut checken.

**Pass:** Bei ~50 s kein Prompt; bei ~90 s ein neuer Prompt und der Check läuft, keine Fehlermeldung. Das Fenster ist fest (OFF-022): Der Check bei ~50 s verlängert es nicht.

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

## Nach dem Lauf

1. [ACCEPTANCE.md §9](ACCEPTANCE.md#9-sign-off-log): neue Zeilen (Datum, Scenario-ID, Pass/Fail, Build, Phone, Host, Evidence).
2. Bei **Fail INV-2b:** Issue #85 kommentieren mit Build, Logcat-Ausschnitt, `auth.log`-Zeile.
3. Bei **Pass INV-2b:** In #85 „verified on device“ + PRD G2 als verified markieren (im Issue-Text oder Folge-PR auf ACCEPTANCE-Spalten).

---

## v1 Release Gate (Erinnerung)

Für ein formales v1 „done“ brauchst du laut [§10](ACCEPTANCE.md#10-v1-release-gate) noch u. a. alle `INV-*`, `ONB-1`, `ONB-2`, `ONB-6`, `CHK-2`, `FAIL-6`, `SEC-1`, `SEC-2`, `Q-3`. Dieser Quick-Run deckt den **Engpass** ab; den Rest in weiteren Sitzungen oder Host-VMs nachziehen.