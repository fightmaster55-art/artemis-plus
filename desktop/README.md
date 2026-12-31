# Artemis+ für Windows und Bazzite

Grundlage ist [Nightjar](https://github.com/RamazanKara/nightjar) von RamazanKara (GPL-3.0-only), der Client vom Entwickler von Rubylight.
Hier liegen nur unsere Änderungen (ab 2026-12-30, ebenfalls GPL-3.0): `patches/` auf den festen Stand in `nightjar.pin`.

Dazugekommen sind: Aussehen und Aufbau der Handy-App, die Steckdose und der Verbrauch über Home Assistant, das Bild vom Ende des letzten Streams,
eigener Name, eigenes Symbol, eigener Datenordner. Updates von Nightjar ersetzen Artemis+ nie. Eine Installation von Nightjar daneben bleibt unberührt.

## Bauen

GitHub Actions > „Artemis+ Desktop" baut bei jedem Push auf `desktop/**` das Windows-Setup und das Flatpak. Die Pakete hängen als Artefakte am Lauf.

Lokal (Linux, zum Ausprobieren):

    git clone https://github.com/RamazanKara/nightjar && cd nightjar && git checkout <commit aus nightjar.pin>
    git submodule update --init --depth 1 protocol/vendor/sdl3-src/SDL
    bash <artemis-plus>/desktop/apply.sh .
    cd protocol && RUSTUP_TOOLCHAIN=1.98.1 cargo build --locked -p nightjar-desktop --features demo-library   # Demo ohne PC

## Tasten und Legion Go

Jede Controller-Taste, auch LT und RT, kann eine Taste oder Maustaste am PC drücken (`desktop-config/src/pc_key.rs`, `desktop-media/src/gamepad/deck_keys.rs`).
Auf einem Legion Go (DMI 83E1, 83N0, 83N1) lädt die App im Vordergrund ein geändertes Profil in InputPlumber (D-Bus), das M1, M2, Desktop, Page und Legion R als seltene Tasten F14 bis F18 schickt. Mit Steam Input kommen Y1 bis M3 ebenso. Beim Verlassen kommt das alte Profil zurück, nach einem Absturz beim nächsten Start (`desktop/src/deck/legion.rs`).
Ohne Gerät ausprobieren: `ARTEMIS_HANDHELD=83N0` und `DBUS_SYSTEM_BUS_ADDRESS` auf einen Bus mit nachgebautem Dienst. Am echten Gerät noch nicht getestet.

## Regeln

- Unsere Stellen tragen `// deck:`. Eigener Code liegt in `desktop/src/deck*`, `desktop-ui/src/deck.rs`, `desktop-ui/src/ui/deck_look.rs`,
  `desktop-ui/src/ui/settings/deck.rs`, `desktop-config/src/deck.rs`.
- Unser Layout ist in Nightjars Tests aus (`crate::deck::layout()`), damit sie Nightjars Verhalten weiter prüfen.
- Farben kommen aus `design/tokens.json`, danach `python3 scripts/gen_design_tokens.py`.
- Die Steckdose wird nur eingeschaltet, nie aus. Das Token von Home Assistant bleibt in der App.
- Neuer Nightjar-Stand: Commit in `nightjar.pin` und `NIGHTJAR_SHA`/`VERSION` im Workflow ändern, Patches mit `git apply --3way` einspielen, Konflikte lösen, Patches neu schreiben.
