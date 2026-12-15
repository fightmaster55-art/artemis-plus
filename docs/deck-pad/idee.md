# Deck-Pad (eigenes Bedienfeld im Deck-Stream)

Interview + idea-refine mit Max am 2026-12-13/15. Plan: [plan.md](plan.md).

## Frage
Wie bekommt jedes Spiel und der Desktop am Fold ein eigenes, gut aussehendes Bedienfeld statt der starren Artemis-Tastaturen?

## Richtung
Natives Bedienfeld in der Deck-App, Baukasten im Raster.
- Ein Feld ist Taste, Trackpad, Stick, Steuerkreuz oder Makro, jedes mit eigener Größe in Rasterfeldern.
- Bei Spielen (nicht-native Auflösung, Bild oben) liegt es unter dem Bild; beim Desktop mit nativer Auflösung überdeckt es den unteren Rand.
- Profile (Spiel, Desktop, Controller), Wechsel von Hand.
- Eine gemeinsame Belegung (Aktionen) für Bedienfeld, Back-Paddles auf dem Außenbildschirm und später den Fold-Grip.

## Alles in Version 1
- Editor direkt im Stream: hinzufügen, ziehen, Größe, Raster
- Trackpad: Klick, 2 Finger scrollen, 3 Finger Rechtsklick, Randwisch wechselt Profil, Empfindlichkeit/Breite einstellbar
- Controller-Profil: Touch-Sticks/-Tasten vorne, 2-4 Paddles auf dem Außenbildschirm
- Vibration, Look im Deck-Stil
- Ein/Aus im Deck-Menü, alte Artemis-Tastaturen bleiben als Option

## Annahmen
- [ ] Touch auf dem Außenbildschirm kommt am Fold 8 während des Streams an (nicht offiziell; berichtet für Fold 6/7). Test zuerst.
- [ ] Fold-Grip sendet Gamepad/Tastatur-Signale, die die App umbelegen kann.
- [ ] Eigener Code in `de/max/sessiondeck/`, Upstream-Merges bleiben konfliktarm.

## Nicht dabei
- Auto-Profil je Spiel (Max wechselt selbst)
- Bedienfeld als Webseite (Latenz)
- Halb-geklappt-Modus
- Editor im Deck-Dashboard, Layouts teilen
- Umbau der alten Artemis-Tastenebene

## Offen
Anzahl und Lage der Paddles nach dem Test.
