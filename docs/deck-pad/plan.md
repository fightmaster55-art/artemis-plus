# Plan: Deck-Pad

Stand 2026-12-15: alle Aufgaben gebaut (Go von Max), Abnahme am Fold offen. Idee und Abgrenzung: [idee.md](idee.md).

## Überblick
Natives Bedienfeld unten im Stream (Game-Activity), gebaut aus Feldern im Raster, gespeichert als Profile (JSON). Alle Felder, die Außenbildschirm-Paddles und externe Controller lösen dieselben Aktionen aus.

## Architektur-Entscheidungen
- Code in `de/max/sessiondeck/pad/`, in `Game.java` nur wenige Haken mit `// deck:` (Upstream-Merges).
- Aktion = kleines Datenobjekt (Taste+Modifier, Maustaste, Scroll, Gamepad-Knopf/Achse, Makro, Profilwechsel). Senden über `NvConnection` (Tastatur/Maus) und `ControllerHandler.reportOscState` (Gamepad), wie die Artemis-Bildschirmsteuerung.
- Profile als JSON-Dateien im App-Speicher (gson ist schon da), Raster: Spalten fest pro Profil, Feld = x, y, w, h in Zellen.
- Bedienfeld klebt immer unten. Wenn es an ist, wird das Bild oben ausgerichtet (wie "Display in Top Center"). Bei nicht-nativer Auflösung liegt es dadurch unter dem Bild, bei nativer überdeckt es unten: kein Sonderfall nötig.
- Außenbildschirm über `androidx.window` (WindowAreaController, Present-on-Area), nur API 34+, sonst aus.
- Pure Logik (Raster, Profile, Gesten-Erkennung, Aktionen) ohne Android-Typen, damit JVM-Tests laufen.

## Aufgaben

### Phase 1: Fundament
- [x] **1 Außenbildschirm-Test** (S, Risiko zuerst). Debug-Option zeigt während des Streams eine Fläche auf dem Außenbildschirm und meldet Berührungen als Toast/Log.
  Fertig wenn: am Fold 8 aufgeklappt, Stream läuft, Touch hinten kommt an, Stream ruckelt nicht. Ergebnis ins Gehirn. Fällt er durch: Paddles (Aufgabe 7) entfallen, Rest bleibt.
- [x] **2 Aktionen und Profile** (M). Aktions-Modell, Sender, Profil-JSON laden/speichern, 2 Startprofile (Desktop: volle Tastatur + Trackpad; Spiel-Beispiel).
  Fertig wenn: JVM-Tests für JSON-Rundlauf und Aktion->Senden-Aufrufe grün.
- [x] **3 Bedienfeld anzeigen** (M). View unten, zeichnet Raster und Tasten aus dem Profil, Tasten senden, Vibration, Ein/Aus im Deck-Menü, Bild oben wenn an.
  Fertig wenn: am Fold tippst du im Desktop-Profil Text in Notepad, Strg+C/V gehen.

### Checkpoint A: Max testet Tippen am Fold

### Phase 2: Kern
- [x] **4 Trackpad** (M). Bewegung mit Empfindlichkeit/Beschleunigung, Tippen = Klick, 2 Finger scrollen, 3 Finger Rechtsklick, Randwisch = Profil weiter. Gesten-Logik mit JVM-Tests.
  Fertig wenn: Tests grün, am Fold Desktop komplett ohne Maus bedienbar.
- [x] **5 Controller-Felder** (M). Stick, Steuerkreuz, Gamepad-Knöpfe, Trigger als Felder; Controller-Startprofil.
  Fertig wenn: Spiel mit Gamepad-Steuerung am Fold spielbar, Windows sieht einen Controller.
- [x] **6 Editor im Stream** (L, ggf. teilen). Bearbeiten-Modus: Feld aus Liste hinzufügen, ziehen, Größe in Zellen, löschen, Aktion zuweisen; Profile anlegen/kopieren/umbenennen/wechseln.
  Fertig wenn: Max baut am Fold ein GTA-Profil ohne Hilfe und es übersteht einen App-Neustart.

### Checkpoint B: Max baut eigene Profile

### Phase 3: Rückseite und Feinschliff
- [x] **7 Paddles auf dem Außenbildschirm** (M, nur wenn 1 bestanden). 2-4 Zonen, Belegung im Profil, Ausrichtung des Außenbildschirms beachten.
  Fertig wenn: Paddles hinten lösen Aktionen aus, Editor kann sie belegen.
- [x] **8 Externe Controller umbelegen** (S). Knöpfe eines Bluetooth-Controllers (später Fold-Grip) pro Profil auf Aktionen legen.
  Fertig wenn: mit irgendeinem BT-Controller eine Taste auf eine Tastaturtaste umgelegt.
- [x] **9 Look** (S). Deck-Stil, Transparenz, Höhe des Felds, Tastenbeschriftung/Icons.
  Fertig wenn: Max sagt, es sieht gut aus.

### Checkpoint C: Abnahme am Fold

## Prüfen pro Aufgabe
- `./build.sh` baut `out/session-deck.apk` ohne Fehler, JVM-Tests grün.
- Am Fold über Wireless-ADB installieren, Screenshot (siehe Gehirn: Fold per Wireless-ADB).
- Upstream-Merge-Test: `git merge --no-commit upstream/moonlight-noir` ohne Konflikte in `pad/`.

## Risiken
| Risiko | Folge | Gegenmittel |
|---|---|---|
| Außenbildschirm-Touch geht am Fold 8 nicht | Paddles fallen weg | Aufgabe 1 zuerst; Ersatz: Paddles erst mit dem Fold-Grip |
| Upstream ändert Game.java | Merge-Konflikte | Haken klein halten, Logik in `pad/` |
| Editor wird fummelig auf Touch | Max nutzt ihn nicht | Raster, große Griffe, Checkpoint B mit Max |
| Build-RAM auf edge | Build bricht ab | APK-Build auf hub/mainpc wie bisher |

## Offene Fragen
- Anzahl/Lage der Paddles: nach Aufgabe 1.
- Grip-Firmware (eigene vs. GP2040-CE/ZMK): beeinflusst nur Aufgabe 8.

## Stand 2026-12-15 (gebaut, am Gerät ungetestet)
- Code: `app/src/main/java/de/max/sessiondeck/pad/` (19 Dateien), Haken in Game.java/ControllerHandler.java mit `// deck:`.
- Tests: `PadLogicTest` (Aktionen, Profile, Trackpad-Gesten, Stick) und `PadViewTest` (Robolectric: Tippen, One-Shot-Shift, WASD-Stick, Gamepad, Editor-Ziehen, Rendern nach /tmp/deck-pad-render). 27 Tests grün.
- Aufgabe 1 ist kein eigener Test-Build: die Paddles melden ihren Status unter Profil … > Paddles hinten, die erste Berührung hinten zeigt einen Toast.
- Einschalten: Zurück-Taste im Stream > „Deck-Pad“. Profile in `files/deck-pad.json`.
- Bauen: Quellen per rsync auf den hub (edge hat zu wenig RAM), dort `./build.sh`.
