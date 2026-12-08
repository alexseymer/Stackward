# Stackward — UI-Flow für Figma / Design

> **Stand:** Code in `app/` (Build dogfood, Navigation in `AppNavigation.kt`).  
> **Zweck:** Funktionalität, Reihenfolge der Schritte und **alle Nutzereingaben** für Layout-Design.  
> **Produkt (v1):** Read-only Health-Check per SSH — keine „Apply“-Aktionen, kein Modell, keine Hintergrund-Checks.

**Quellen:** [PRD.md](../PRD.md), `AppNavigation.kt`, `OnboardingScreen.kt`, Dashboard/Settings.

---

## 1. Kurzbeschreibung

Stackward verbindet sich **nur auf Anfrage** per SSH mit Linux-Hosts des Nutzers, führt dort `~/.stackward/check.sh` aus und zeigt strukturierte **Issues** (Severity, Typ, Nachricht, optional **Advice** zum Kopieren). Bei Erstsetup installiert die App **öffentlichen SSH-Key** und **check.sh** als der gewählte SSH-User — das Setup-Passwort wird danach gelöscht.

| Invariante | UI-Konsequenz |
|------------|----------------|
| Read-only | Keine Apply-Buttons; Advice nur Text (selektierbar) |
| Kein Background-SSH | Check nur nach Nutzeraktion + Freigabe |
| Biometrisch / Schlüssel-Passwort | Vor SSH: System-Biometrie oder Passwort-Dialog |
| Multi-Host | Dashboard-Liste; Onboarding pro neuem Host |

---

## 2. Sichtbare Screens (Navigation)

Die App hat **keinen** klassischen `NavHost` mit vielen Routen — nur diese Destinationen:

```mermaid
flowchart TD
    Start([App-Start]) --> Route{Profil vorhanden<br/>oder Onboarding SUCCESS?}
    Route -->|nein| OB[Onboarding]
    Route -->|ja| DASH[Dashboard]

    DASH -->|Host-Zeile tippen| DET[Host-Detail]
    DASH -->|FAB +| OB
    DASH -->|Zahnrad| SET[Settings]

    DET -->|Zurück| DASH
    SET -->|Zurück| DASH
    OB -->|Fertig / Abbrechen*| DASH

    SET -->|Panic Revoke| OB

    style OB fill:#e3f2fd
    style DASH fill:#e8f5e9
```

\* **Abbrechen** beim Onboarding (Zurück-Pfeil in der AppBar) nur, wenn vom Dashboard gestartet (`+`); beim ersten Start ohne Hosts **kein** Zurück.

**Nicht in der Navigation** (Legacy im Repo, aktuell nicht erreichbar): Logs, Log-Analyzer, Connections — für Figma **ignorieren**.

---

## 3. Globale Overlays (über allen Screens)

Diese Elemente liegen **über** dem jeweiligen Screen und sollten als **Modal / Dialog** in Figma modelliert werden.

| Overlay | Wann | Eingaben | Aktionen |
|---------|------|----------|----------|
| **Passwort: Schlüssel entsperren** | Gerät nutzt software-geschützten Ed25519-Schlüssel (kein starkes Biometrie-Keystore) | Passwort (Pflicht) | OK, Abbrechen |
| **Passwort: Schlüssel anlegen** | Beim ersten Generieren ohne Biometrie-Keystore | Passwort + Wiederholung (Mindestlänge) | OK, Abbrechen |
| **Biometrie** (System) | Vor SSH: Key generieren, Provisionierung, Check, Key-Rotate, Panic | Keine App-Felder — System-Prompt | Bestätigen / Abbrechen |
| **Bestätigungs-Dialoge** (Settings) | SSH-Key rotieren, Notfall-Widerruf | Keine — nur Text | Bestätigen, Abbrechen |
| **Snackbar** | z. B. „Befehl kopiert“, kurze Statusmeldungen | — | — |

**Titel/Beschreibung Biometrie beim Check:** DE: *„Hosts prüfen“* / *„Bestätige, damit die App deinen SSH-Schlüssel nutzen darf“* (`unlock_title` / `unlock_subtitle`).

---

## 4. Onboarding-Assistent (`ProvisionStep`)

**Titel AppBar:** „Stackward setup“ / Setup.

**Lineare Reihenfolge** (nur vorwärts durch Buttons; bestimmte Schritte erlauben Zurück):

```mermaid
stateDiagram-v2
    [*] --> PREP_INFO
    PREP_INFO --> INPUT: Weiter
    INPUT --> PREP_INFO: Zurück zur Vorbereitung
    INPUT --> CONFIRM: Verbinden & prüfen
    CONFIRM --> INPUT: Zurück
    CONFIRM --> PROVISIONING: Installieren
    PROVISIONING --> SUCCESS: fertig
    SUCCESS --> Dashboard: Fertig
```

### Schritt 0 — `PREP_INFO` (Vorbereitung, keine Host-Eingaben)

| UI-Element | Inhalt / Verhalten |
|------------|-------------------|
| Info-Icon + Überschrift | Empfehlung: dedizierter Low-Privilege-User |
| Fließtext | Warum Agent-User; erhöhte Konten später mit Warnung |
| **Karten-Block (Monospace)** | Admin-Befehl: `sudo adduser stackward-agent` |
| Button | **Befehl kopieren** |
| Hinweis | Nach User-Erstellung: einmal Passwort wie ssh-copy-id |
| Footer | Build-Version (`versionName` / `versionCode`) |
| **Primary CTA** | **Weiter zu Verbindungsdaten** |

**Nutzer-Eingaben:** keine.

---

### Schritt 1 — `INPUT` (Verbindung & einmaliges Login)

**Intro-Text:** Einmal-Passwort nur im Speicher, für Key-Installation, danach gelöscht.

#### Pflichtfelder (für „Weiter“)

| Feld | Typ | Default / Platzhalter | Validierung |
|------|-----|------------------------|-------------|
| **Host / IP** | Text, eine Zeile | `192.168.1.10` | Nicht leer |
| **SSH-Port** | Text/Zahl | `22` | Gültige Zahl |
| **Agent SSH User** | Text | `stackward-agent` | Nicht leer; User muss auf Host existieren |
| **Agent SSH-Schlüssel** | Ablauf | — | Button **„Agent SSH-Schlüssel generieren“** → öffentlicher Key sichtbar; **Pflicht vor Weiter** |
| **Login-Methode** | Zwei Chips | Passwort (Standard) / Key bereits installiert | Siehe unten |

#### Login-Methode: Passwort (ssh-copy-id)

| Feld | Pflicht | Hinweis |
|------|---------|---------|
| **Einmaliges SSH-Passwort** | Ja | Maskiert; wird nie persistiert |

#### Login-Methode: Key bereits installiert

| Feld | Pflicht | Hinweis |
|------|---------|---------|
| **Private Key (PEM)** | Ja *oder* generierter Agent-Key | Multiline; readonly wenn „On-device agent SSH key“ gefüllt |
| Link | optional | **„Anderen Private Key einfügen“** |
| **Key-Passphrase** | Nein | Nur wenn PEM eingefügt (nicht bei reinem Agent-Key) |

#### Optionale Felder

| Feld | Typ | Platzhalter |
|------|-----|-------------|
| **Port-Knock-Sequenz** | Text | `7000,8000,9000` |
| **Jump Host nutzen** | Switch | — |
| → **Jump Host / Bastion** | Text | `bastion.example.com` | Nur wenn Switch an |
| → **Jump SSH-Port** | Text | `22` | Nur wenn Switch an |

#### Weitere UI auf INPUT

| Element | Verhalten |
|---------|-----------|
| **Agent SSH-Schlüssel generieren** | Lädt Biometrie/Passwort; zeigt **Public-Key-Karte** (kopierbar, Hinweis Keystore vs. software) |
| **Zurück zur Vorbereitung** | → `PREP_INFO` |
| **Verbinden & Key-Installation prüfen** | Disabled bis Pflicht erfüllt; testet SSH, zeigt **Probe-Ausgabe** (Monospace) unter dem Button |
| Fehlerzeile | Rot unter dem Formular |

**Zwischenaktion vor CONFIRM:** Verbindungstest (kein separater Screen).

---

### Schritt 2 — `CONFIRM` (Zusammenfassung)

| UI-Element | Inhalt |
|------------|--------|
| Überschrift | Key-Installation bestätigen |
| Text | Was passiert: `authorized_keys` + `~/.stackward/check.sh` für User `%username%` |
| Karte | SSH-Probe-Ausgabe (wenn vorhanden) |
| **Warnkarte (conditional)** | Wenn Root / passwordless sudo erkannt: roter Container, Checkbox **„Ich verstehe und will diesen privilegierten Account“** — **Pflicht** vor Install |
| Karte (Monospace) | **Setup-Vorschau** (Shell/SSH-Schritte) |
| Hinweis | Passwort wird nach Erfolg aus dem Speicher gelöscht |
| **Zurück** | → `INPUT` |
| **SSH-Key installieren & verifizieren** | → `PROVISIONING` (+ Biometrie) |

**Nutzer-Eingaben:** nur ggf. Checkbox „erhöhte Rechte“.

---

### Schritt 3 — `PROVISIONING` (Ladezustand)

| Element | Inhalt |
|---------|--------|
| Linear Progress | Unbestimmt |
| Text | Installiert `authorized_keys`, verifiziert Login |
| Subtext | Bei Jump Host: zuerst Bastion, dann Ziel |
| Circular Progress | — |

**Keine Eingaben**, kein Abbrechen in der UI.

---

### Schritt 4 — `SUCCESS` (Erfolg)

| Element | Inhalt |
|---------|--------|
| Erfolgskarte | Host:Port, optional Jump, Agent-User, Host-Key-Fingerprint(s) |
| Optional | Verifikations-Ausgabe (Monospace) |
| **Fertig** | → Dashboard (erster Check kann manuell) |

**Beim Hinzufügen weiterer Hosts** vom Dashboard: AppBar **Zurück** → Dashboard ohne Speichern (wenn noch nicht SUCCESS).

---

## 5. Dashboard (Start nach Setup)

**AppBar-Titel:** App-Name „Stackward“.

| Aktion | Ort | Folge |
|--------|-----|-------|
| **Alle prüfen** | Icon Refresh (nur wenn ≥1 Host) | Biometrie → SSH-Check alle Hosts; Spinner in AppBar |
| **Einstellungen** | Icon Zahnrad | → Settings |
| **Host hinzufügen** | FAB `+` | Onboarding von vorn (`PREP_INFO`), mit Zurück zum Dashboard |
| **Host öffnen** | Tipp auf Karte | → Host-Detail |
| **Jetzt prüfen** | Refresh auf Kartenzeile | Biometrie → Check nur dieser Host |

### Leerzustand

Zentrierter Text: *„Noch keine Hosts — tippe + um einen zu verbinden.“*

### Host-Zeile (Liste)

| Visual | Daten |
|--------|--------|
| **Status-Punkt** (Farbe) | Grau = nie geprüft; Rot = unreachable; Gelb = stale; Grün = clean; Orange/Rot bei Issues je Severity |
| **Titel** | Hostname/IP |
| **Subtitle** | Issue-Anzahl, Blind Spots, „zuletzt geprüft“ (siehe `UiText.statusLabel`) |
| Optional | Fehlertext rot |
| **Refresh-Icon** | Während Check: kleiner Spinner statt Icon |

**Eingaben:** keine — nur Taps.

---

## 6. Host-Detail

**AppBar:** Hostname; **Zurück**; **Check now** (Refresh).

| Block | Inhalt |
|-------|--------|
| Meta | „Zuletzt geprüft: …“ (Datum/Uhrzeit) |
| Fehler | „Check fehlgeschlagen: …“ + Button **Erneut versuchen** |
| Leer | „Noch keine Ergebnisse — Refresh tippen.“ |
| **Issues (N)** | Liste von Karten je Issue: `[SEVERITY] type`, Message, optional **Advice** (kopierbar) |
| Leer-Issues | „Keine — Host wirkt sauber.“ oder „Keine in dem, was gelesen werden konnte.“ |
| **Blind spots** | Bullet-Liste fehlender `coverage`-Quellen + Erklärertext |

**Eingaben:** keine; Check nur über Refresh/Erneut versuchen (+ Biometrie).

**Severity-Farben in Figma:** critical → rot; high → orange; medium → gelb (Dashboard aggregiert worst issue).

---

## 7. Settings — „Security & settings“

**Hinweis Multi-Host:** Verbindungskarte zeigt aktuell **das erste** gespeicherte Profil (kein Host-Picker in der UI).

### Karte: Connection health

| Zeile (read-only) | Quelle |
|-------------------|--------|
| `host:port` | Profil |
| Jump host (optional) | Profil |
| Last success / failure | Timestamps formatiert |
| Last error | Rot wenn gesetzt |
| Fußnote | SSH-Retry mit Backoff |

### Karte: Audit log

| Element | Aktion |
|---------|--------|
| Einträge-Anzahl | Text |
| **Export JSON** | System „Datei speichern“-Picker |

### Karte: Credential actions (hervorgehoben, errorContainer-Farbe)

| Button | Flow |
|--------|------|
| **SSH-Key rotieren** | Dialog bestätigen → Biometrie → Hintergrundarbeit; Busy-Spinner |
| **Notfall-Widerruf** | Dialog → Biometrie → Keys auf Server entfernen + lokal löschen → optional Audit-Export → zurück zu Onboarding |

**Eingaben:** nur in Bestätigungsdialogen und Biometrie; Export = Dateiname vom System.

---

## 8. Aktionen, die SSH auslösen (für Flow-Notizen)

| Nutzeraktion | Biometrie / Unlock |
|--------------|-------------------|
| Agent-Key generieren (Onboarding) | Ja |
| Setup installieren | Ja |
| Dashboard: alle / einzeln prüfen | Ja |
| Host-Detail: prüfen | Ja |
| Key rotieren / Panic | Ja |

Abbrechen bei Biometrie → Fehlermeldung *„Nicht entsperrt — es wurde nichts geprüft“* (kein SSH).

---

## 9. Figma-Empfehlung: Frame-Liste

| Frame-ID (Vorschlag) | Screen / Zustand |
|----------------------|------------------|
| `00-overlay-unlock-pw` | Passwort-Dialog entsperren |
| `00-overlay-unlock-bio` | Platzhalter System-Biometrie |
| `01-onb-prep` | PREP_INFO |
| `02-onb-input-password` | INPUT, Chip Passwort |
| `02-onb-input-key` | INPUT, Chip Key + PEM |
| `02-onb-input-jump` | INPUT, Jump Host an |
| `02-onb-pubkey` | INPUT nach Key-Generierung |
| `03-onb-confirm` | CONFIRM normal |
| `03-onb-confirm-elevated` | CONFIRM + Warn-Checkbox |
| `04-onb-provisioning` | PROVISIONING |
| `05-onb-success` | SUCCESS |
| `10-dash-empty` | Keine Hosts |
| `11-dash-list` | Mehrere Host-Zeilen + Farbvarianten |
| `12-dash-checking` | AppBar-Spinner / Zeilen-Spinner |
| `20-detail-clean` | Keine Issues |
| `21-detail-issues` | Issue-Karten + Advice |
| `22-detail-blind` | Blind spots |
| `23-detail-error` | Fehler + Retry |
| `30-settings` | Standard |
| `31-settings-rotate-dialog` | Rotate-Confirm |
| `32-settings-panic-dialog` | Panic-Confirm |

**Komponenten:** AppBar (mit/ohne Back), FAB `+`, Host-Row, Issue-Card, Monospace-Card, FilterChips (Login), Switch (Jump), Primary/Outlined Buttons, Snackbar.

**Designsystem:** [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md) — Tokens aus Figma-HTML `Stackward – UI-Flow.html`; Compose in `ui/theme/`.

**Sprachen:** `values/strings.xml` (EN), `values-de/strings.xml` (DE) — gleiche Keys, für Copy in Figma DE oft passender.

---

## 10. Was die App dem Nutzer *nicht* abfragt (bewusst)

- Kein Cloud-Login, kein Team-Account  
- Keine Cron-Intervalle / Push-Benachrichtigungen  
- Keine Ausführung von `advice` oder Admin-Befehlen aus der App  
- Kein Import von KI-Modellen  
- Proxmox/Docker nur als Linux-Host — keine extra Proxmox-UI  

---

## 11. Abweichungen Spec ↔ Code (für realistisches Design)

| Thema | PRD / Wunsch | UI heute |
|-------|----------------|----------|
| `check.sh` nur per App-Onboarding | App installiert Skript | Setup-Flow und Bestätigungstexte **sagen** das; Implementierung teilweise noch bootstrap-lastig (siehe PRD §11) — Texte in UI trotzdem so planen |
| Biometrie zwingend pro SSH | Invariante | Unlock-Flow vorhanden; Geräte ohne Biometrie: Passwort-sealed Key |
| Settings bei mehreren Hosts | — | Nur **erstes** Profil in Connection-Karte — kein zweites Layout nötig, bis Product Host-Wahl ergänzt |

---

*Bei UI-Änderungen in Kotlin dieses Dokument im gleichen Commit anpassen (PRD R5: Docs mit Code halten).*