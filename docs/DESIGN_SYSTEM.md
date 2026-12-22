# Stackward — Designsystem

**Quelle der Wahrheit:** `docs/design-reference/ui-flow-project/*.dc.html`  
(Kopie des Design-Chat-Exports `Stackward – UI-Flow-project`.)

Die große Einzeldatei `Stackward – UI-Flow.html` ist nur ein Browser-Bundle — **nicht** für Pixel-Specs verwenden.

**Compose-Mapping:** `app/.../ui/theme/DcDesign.kt` + `StackwardScaffold.kt` + Screen-Composables.

## Canvas

| Token | Hex | Verwendung |
|--------|-----|------------|
| Canvas / Surface | `#FAFAFC` | App-Hintergrund, Top-Bar |
| Row | `#FFFFFF` | Dashboard-Zeilen, Issue-Karten |
| Divider | `#E1E2E8` | Trennlinien zwischen Host-Zeilen |
| Code block | `#EEF0F4` | Empfehlung / SSH-Blöcke |
| On surface | `#1B1B1F` | Titel, Body |
| Muted | `#5B5E66` | Statuszeilen, Labels |
| Primary | `#2457A6` | FAB, Kopieren-Links, Primary-Buttons |
| Error text | `#B3261F` | Fehler unter Host-Zeile |

## Layout (aus `.dc.html`)

| Element | Spec |
|---------|------|
| Top bar | 64 dp, Titel 22 sp / weight 400, Icons `#1B1B1F` (nicht primary-blau) |
| Dashboard-Zeile | min 72 dp, flach weiß, `border-bottom` Divider, Punkt 14 dp |
| FAB | 56×56 dp, Eckradius **16 dp** (kein Kreis), Schatten, `#2457A6` |
| Issue-Karte | weiß, 1 px `#E1E2E8`, radius 16 dp, Badge + Mono-Typ, „Kopieren“ als Text-Button |
| Primary button | 48 dp hoch, radius 24 dp (Pille) |

## Frames

Siehe `canvas.json` im Design-Ordner — 22 Artboards (390×844), Dateinamen `10-dash-empty`, `11-dash-list`, `21-detail-issues`, …

## Dogfood

System-Dark-Mode: `StackwardTheme` folgt `isSystemInDarkTheme()`; UI-Farben für Listen/Karten über `LocalDcPalette` (`DcDesign.Light` / `DcDesign.Dark`).

## Pflege

Design ändern → `.dc.html` im Ordner aktualisieren → `DcDesign.kt` / betroffene Composables anpassen.