# Übergabe: Artemis+ / Deck-Stream (Fork von Artemis)

Stand 2026-12-24, Branch `deck`. Für eine andere KI oder einen Menschen, der hier weitermacht.
Besitzer: Max (spricht Deutsch, testet auf einem Samsung Galaxy Z Fold 8 Ultra). Antworten an Max kurz und auf Deutsch.

## Was das ist
Ein Fork von **Artemis** (ClassicOldSong/moonlight-android, Branch `moonlight-noir`), einem Moonlight-Client fürs
Game-Streaming vom PC (Sunshine/Apollo) aufs Android-Handy. Upstream-Stand der Basis: Commit `c5cf27f4`.
Wir haben zwei Apps daraus gemacht (zwei Gradle-Flavors, gleicher Code):

| Flavor | applicationId | Name | Zweck |
|---|---|---|---|
| `nonRoot_game` | `de.max.sessiondeck` | Deck Stream | Max' "Session Deck"-App: WebView auf https://homeass.net (privates Dashboard) + Artemis-Streaming. Für Fremde ohne den Server nur halb nützlich. |
| `artemis` | `de.max.artemis` | **Artemis+** | Eigenständiges Artemis mit unseren Extras, startet direkt in Artemis' PC-Liste. **Das ist die App, an der zuletzt gearbeitet wurde.** Version `20.2.6-plus5`. |

## Was wir eingebaut haben
1. **Deck-Pad** (Hauptarbeit, `app/src/main/java/de/max/sessiondeck/pad/`, ~2200 Zeilen): eigenes Bedienfeld unten im Stream statt der starren Artemis-Bildschirmtastatur.
   - Raster-Baukasten: Felder = Taste, Trackpad, Stick, Steuerkreuz, Gamepad-Knopf, Makro, Profilwechsel.
   - Profile als JSON (`files/deck-pad.json` im App-Speicher), Startprofile in `PadDefaults` (Desktop QWERTZ + Trackpad rechts, Desktop US, Spiel, Controller).
   - Editor direkt im Stream (Felder hinzufügen, ziehen, Größe, Aktion zuweisen, Profile anlegen/umbenennen).
   - Trackpad-Gesten: Tippen = Klick, 2 Finger scrollen, 3 Finger Rechtsklick, Randwisch = nächstes Profil.
   - Höhe des Felds je Profil, 15-85 % in 1-%-Schritten oder "Automatisch".
   - **Rück-Paddles auf dem Außenbildschirm** des Fold (`RearPaddles`, `androidx.window` WindowAreaController / Present-on-Area, API 34+), abschaltbar, Status in der Pad-Leiste ("Hinten ✓/✕").
   - Externe Controller-Knöpfe pro Profil umbelegbar (`PadRemapDialogs`, Haken in `Game.java`).
   - Senden: Tastatur/Maus über `NvConnection`, Gamepad über Artemis' `ControllerHandler` (virtueller Controller).
   - **Legion Go 2** (`LegionGo2`, Stream-Menü > Eingabe > "Legion Go 2"): alle Tasten des Geräts als Overlay, um die ATM10-Controller-Mod ohne das Gerät zu testen.
     Zwei Profile mit `overlay = true` (ganzer Bildschirm, Lücken gehen ans Bild): "Legion Go 2" (offenes Fold, alles unter dem 16:10-Bild) und "Legion Go 2 breit" (ab 1,5:1, an den Rändern).
     Y1, Y2, Y3, M1, M2, M3 senden F13 bis F18 (Windows-VK direkt, Android kennt die Tasten nicht). Legion L/R senden nichts, wie am Gerät. Test: `PadOverlayTest`, `LegionGo2Test`.
     Anpassbar wie jedes Deck-Pad-Profil, dazu Deckkraft, Höhe, Lage (über dem Bild / Fläche unten), Vibration und "Auf Original zurücksetzen". `Profile.device` markiert die Legion-Profile, `Data.forDevice` öffnet das zuletzt benutzte.
     Zurück: "Deck-Pad" im Menü, 3 Finger oder ☰ > "Zurück zum Deck-Pad" öffnen immer das zuletzt benutzte normale Profil (`Data.ordinary`).
2. **DeckMenu**: Zurück-Taste im Stream öffnet ein eigenes Menü (Karte oben, Version sichtbar) statt Artemis' GameMenu; Einträge pro PC konfigurierbar (`DeckMenuConfig`). Dort: Deck-Pad an/aus, Maus-Modus, PiP, Beenden ohne Rückfrage-Dialog.
3. **DeckSettingsSearch**: Suchleiste in den Stream-Einstellungen.
4. **Automatisch optimieren** (`app/src/main/java/de/max/sessiondeck/auto/`, Einstellung `deck_auto_tune`: full/bitrate/off).
   - `BitrateGovernor` (reine Logik): Bitrate im laufenden Stream, ein Messwert pro Sekunde (Bildverlust, Verzögerung, Dekodierzeit, Hitze).
   - `StartPlan` (reine Logik): Start-Bitrate aus dem, was dieselbe Leitung zuletzt gehalten hat; bei bekannt langsamer Leitung erst 60 FPS, dann 75 % / 50 % Auflösung; AV1 bei knapper Bitrate, wenn der Codec auf "Automatisch" steht.
   - `AutoTune`: Anbindung an `Game`. Gelernt wird je PC und Netzart (wifi/cell/eth, +vpn). Obergrenze ist immer die eingestellte Bitrate.
   - Live-Änderung über `GET /bitrate?bitrate=<kbps>` (HTTPS, gekoppeltes Gerät): Rubylight, Vibepollo, Vibeshine, Foundation Sunshine. Sunshine und Apollo kennen das nicht, dort wird nur der nächste Start angepasst.
   - Menü-Kachel `auto` (neue id in `DeckMenuConfig.IDS`). `AutoTune.label()/isOn()/toggle()` sind für andere Oberflächen gedacht.
5. **Aussehen von Artemis+** (`app/src/main/java/de/max/sessiondeck/ui/`, Farben in `app/src/artemis/res/values/deck_palette.xml`, Bausteine in `DeckUi`).
   - `HomeActivity`: Startseite mit letztem Stream, früheren Streams und allen Apps. `PcView` bleibt Launcher-Komponente und leitet dorthin weiter, damit das Icon auf dem Homescreen nicht verschwindet.
   - `DeckNav`: Leiste unten (Start, PCs, Einstellungen). `SettingsHub`: Einstellungen nach Themen; neue Kategorien in `preferences.xml` brauchen einen `android:key` und einen Platz in `SettingsHub.TOPICS` (Test prüft das).
   - `DeckMenu`: Panel mit Reitern. Neue Kachel: Eintrag in `item()` bzw. `tabItems()`.
   - `StreamPreview`: letztes Bild je PC und App (`files/stream-preview/`), per PixelCopy in `Game.stopConnection()` und `onPause()`. Einstellung `deck_stream_preview`.
   - `KeyboardTap` / `ThreeFingerTap`: Tippen mit 3 Fingern in jedem Maus-Modus, Einstellung `deck_three_finger` (pad/android/full/off). Auf dem Trackpad des Deck-Pads bleiben 3 Finger der Rechtsklick.
   - Bildschirme als PNG: `HomeUiTest` rendert nach `/tmp/deck-ui-render`. Schrift Figtree (OFL), Icons Lucide (ISC), Lizenzen in `docs/licenses/`.
6. **Dateitransfer** (`de/max/sessiondeck/files/`): Bildschirm `FilesActivity` (Zurück-Menü "Dateien", PC-Auswahl der Startseite, PC-Liste lange drücken, Android-Teilen "An PC senden"), Warteschlange `Transfers`, Vordergrunddienst `TransferService`, Protokoll `PcFiles`.
   - Nutzt die Native API von **Rubylight** (`/api/native/v1/files`, dort `docs/native-api.md`, "Files") über den Streaming-HTTPS-Port mit dem Kopplungs-Zertifikat. Sunshine/Apollo haben das nicht, dann erscheint ein Hinweis.
   - Auf dem PC nötig, eins von beiden (Rubylight schaltet sie getrennt):
     - "Freigegebene Ordner" (Einstellungen, Netzwerk) und je Gerät "Lesen" oder "Lesen und schreiben"; mit Unterordnern (`/api/native/v1/folders`).
     - "Dateiübertragung" an und je Gerät "Dateien hochladen"/"Dateien herunterladen"; PC-Ordner `Downloads\Rubylight`.
   - Auf dem Handy landet alles in `Downloads/Artemis`.
   - Haken: `NvHTTP.deckCall`, Eintrag in `PcView`. Tests: `files/*Test` gegen einen nachgebauten Server.
7. Nur Deck-Flavor: `MainActivity` (WebView), `DeckStreamBridge` (JS-Brücke für homeass.net: Hosts listen/koppeln, Stream starten).
8. **Tailscale eingebaut** (`de/max/sessiondeck/tailnet/`, Go-Quellen in `tailnet/`): nur Artemis+ ist im Tailnet, das Handy braucht kein VPN.
   - Bildschirm `TailnetActivity` (Einstellungen "Tailscale" und PC hinzufügen): im Browser anmelden, PC aus der Liste antippen, abmelden.
   - `libtailnet.so` ist Tailscales Bibliothek `tsnet` (Userspace, kein VpnService). Jeder Tailnet-PC 100.x.y.z bekommt eine eigene Loopback-Adresse 127.x.y.z mit denselben Ports (HTTP/HTTPS/RTSP über TCP, Video/Steuerung/Ton über UDP).
     `Tailnet.route()` tauscht die Adresse erst beim Verbinden (Haken in `NvHTTP` und `NvConnection`), gespeichert bleibt die Tailscale-Adresse. moonlight-common-c ist unverändert.
   - Läuft nur, solange ein Bildschirm der App offen ist (3 Minuten Nachlauf). Keine Protokolle an Tailscale. Der Schlüssel liegt in `no_backup/tailnet`.
   - Grenze: andere Apps auf dem Handy können die Loopback-Ports ansprechen, solange Tailscale läuft. Streamen und Steuern verlangt weiter die Kopplung.
   - `libtailnet.so` liegt fertig im Repo (trotz `.gitignore`), Gradle braucht kein Go. Neu bauen nur nach Änderungen: `ANDROID_NDK_HOME=... tailnet/build.sh`. Tests mit nachgestelltem Tailnet: `cd tailnet && go test ./engine`.
9. **PC ein- und ausschalten** (`de/max/sessiondeck/power/`, Bildschirm `PowerActivity`, Einstellungen "PC ein- und ausschalten").
   - `PowerOn`: "Starten" bei nicht erreichbarem PC sendet Wake-on-LAN vom Handy und über Home Assistant (`wake_on_lan.send_magic_packet`, Integration optional) und schaltet die Steckdose ein, wenn sie aus ist. `HomeActivity` wartet auf ONLINE und startet dann den Stream. Die Steckdose wird nie ausgeschaltet.
     Artemis' Verknüpfungen nutzen `PowerOn.plugOn` (Haken in `ShortcutTrampoline`).
   - Grenze: Ist die Steckdose an und der PC heruntergefahren, hilft nur Wake-on-LAN aus dem ausgeschalteten Zustand (BIOS).
   - `PcSleep`: Mond auf der Startseite und "PC schlafen legen" im Stream-Menü, über `/power-actions/v1` von Rubylight/Vibepollo. Je Gerät auf dem PC zu erlauben ("Energiesparmodus"). Beendet Stream und App erst, wenn der PC das Schlafen erlaubt.
   - Watt-Anzeige: Sensor aus Home Assistant, Startseite alle 5 s, Stream-Menü beim Öffnen.
   - Adresse und Token liegen nur in `PowerConfig` (eigene Datei `deck_power`, unverschlüsselt im App-Speicher, nicht in den Profilen). Tailscale-Adressen laufen über das eingebaute Tailscale, nur Ports ab 1030.
   - Tests: `power/*Test` gegen nachgebautes Home Assistant und nachgebauten PC.
10. **Koppeln per QR-Code von Rubylight** (`de/max/sessiondeck/pairing/`, "PC hinzufügen" → "QR-Code von Rubylight scannen").
   - Der Code enthält `rubylight://pair?v=1&host&port&otp&pass&id&fp&name` (Rubylight: `client/protocol/core/src/pairing_uri.rs`), einmalig und drei Minuten gültig. Rubylight koppelt neue Geräte nur im eigenen Netzwerk.
   - `QrPairing` nutzt Artemis' Einmal-PIN-Kopplung (`otpauth`) und bricht ab, wenn das Zertifikat des PCs nicht zu `fp` passt (Haken `deckCertCheck` in `PairingManager`). Der PC wird erst nach dem Koppeln gespeichert, eine bestehende Kopplung mit anderem Zertifikat nie ersetzt.
   - Scannen koppelt sofort. Ein von außen geöffneter Link (Kamera-App, Browser; Filter nur im Artemis+-Manifest) fragt immer erst nach.
   - Kamera: CameraX, Lesen: ZXing, alles auf dem Handy. Tests: `pairing/*Test` gegen einen nachgebauten PC. Die Kamera selbst ist nur am Gerät prüfbar.

Idee und Plan des Deck-Pads mit allen Entscheidungen: `docs/deck-pad/idee.md`, `docs/deck-pad/plan.md`.

## Regeln im Code
- Jeder Eingriff in Artemis-Code (`com/limelight/...`) ist mit `// deck:` markiert und klein gehalten. Eigene Logik gehört nach `de/max/sessiondeck/`. Übersicht: `git grep -n "// deck:" -- app/src/main/java/com`.
  Haken sitzen in `Game.java` (Pad anlegen, PiP, Tasten an Pad, Menü), `ControllerHandler.java` (Pad-Gamepad), `StreamSettings.java` (Suche).
- Pure Logik (Raster, Profile, Gesten, Stick-Mathe) ohne Android-Typen, damit JVM-Tests laufen.
- **Falle Zeilenenden:** `ControllerHandler.java` (und weitere Artemis-Dateien) haben CRLF. Beim Ersetzen mit Skripten CRLF erhalten, sonst ist die ganze Datei im Diff.
- Upstream holen: `git remote add upstream https://github.com/ClassicOldSong/moonlight-android && git fetch upstream && git merge upstream/moonlight-noir`.
- Versionsnummer von Artemis+: Zeile `def artemisPlus = N` oben in `app/build.gradle`; bei jeder Version für Max hochzählen. Daraus entstehen Name (`20.2.6-plusN`, steht im Zurück-Menü) und versionCode (1000 + N).
- Release für Obtainium: Zahl hochzählen, pushen, dann auf GitHub Actions > "Artemis+ Release" > Run workflow. Der Tag heißt genau wie die Version. Braucht die Secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` und `KEY_PASSWORD`.
- Commits: Conventional Commits, deutsch oder englisch, z. B. `feat(deck): ...`.

## Bauen
Voraussetzungen: JDK 17, Android SDK (build-tools 35), NDK (für moonlight-common-c), ca. 8 GB RAM.
```
git submodule update --init --recursive   # moonlight-common-c, nur bei frischem Klon
./gradlew assembleArtemisRelease          # Artemis+ -> app/build/outputs/apk/artemis/release/
./gradlew testArtemisDebugUnitTest --tests 'de.max.*'   # unsere Tests (JVM + Robolectric)
```
`build.sh` baut beide Flavors nach `out/` (pfade auf Max' Rechner zugeschnitten).

**Signierung:** Der echte Schlüssel liegt nur bei Max (`~/.config/hub/session-deck-apk.keystore`, nicht im Paket).
Fehlt er, signiert Gradle das Release mit dem Debug-Schlüssel. Folge: so gebaute APKs lassen sich **nicht als Update**
über Max' installierte Version spielen (Signatur anders), nur nach Deinstallation. Für Max' Geräte am Ende auf seinem Rechner bauen.

## Tests
`app/src/test/java/de/max/sessiondeck/`: `pad/PadLogicTest` (Aktionen, Profile, JSON, Gesten, Stick), `pad/PadViewTest`
(Robolectric: Tippen, One-Shot-Shift, WASD-Stick, Gamepad, Editor-Ziehen, rendert Profile als PNG nach `/tmp/deck-pad-render`),
plus `DeckMenuConfigTest`, `DeckSettingsSearchTest`, `DeckStreamBridgeTest`. Stand 2026-12-24: alle 32 grün.
Ohne Filter laufen auch Artemis' eigene Tests (`com.limelight.*`): 5 davon scheitern unter Robolectric
(LayoutInflationTest, SimpleStartupTest, StartupTest, ProfilesNavigationTest). Sie betreffen Dateien, die wir nicht geändert haben (Altlast von upstream).

## Stand und offene Punkte
- Alles aus dem Plan ist gebaut (plus1 bis plus5), **aber am echten Fold noch nicht abgenommen**. Max muss testen:
  Tippen im Desktop-Profil, Trackpad, Controller-Profil in einem Spiel, Editor, Außenbildschirm-Paddles, Zurück-Menü zeigt `20.2.6-plus5` oben.
- Größtes Risiko: Touch auf dem Außenbildschirm während des Streams (für Fold 6/7 berichtet, für Fold 8 undokumentiert).
  Fällt das durch, entfallen nur die Paddles.
- Nicht gewollt (bewusst weggelassen): automatisches Profil je Spiel, Bedienfeld als Webseite, Halb-geklappt-Modus, Editor im Dashboard.
- Bild oben statt mittig: Artemis-Option "Display in Top Center" (Stream-Einstellungen), wirkt nur bei nicht-nativer Auflösung.

## Was nicht im Paket ist
Signierschlüssel und Passwort, `local.properties` (SDK-Pfad, selbst anlegen oder `ANDROID_HOME` setzen), Build-Ausgaben, Max' Server (homeass.net).
