#!/bin/bash
# Builds the Deck APK (Deck WebView + Artemis streaming) -> out/session-deck.apk.
# Signing key and its password live outside the repo in ~/.config/hub/session-deck-apk.*; updates need the same key.
set -euo pipefail
cd "$(dirname "$0")"
./gradlew -q assembleNonRoot_gameRelease assembleArtemisRelease --console=plain
mkdir -p out
cp app/build/outputs/apk/nonRoot_game/release/app-nonRoot_game-arm64-v8a-release.apk out/session-deck.apk
# deck: standalone Artemis+ (de.max.artemis), same key
cp app/build/outputs/apk/artemis/release/app-artemis-arm64-v8a-release.apk out/artemis-plus.apk
~/android-sdk/build-tools/35.0.0/apksigner verify out/session-deck.apk && echo "OK: $(pwd)/out/session-deck.apk"
~/android-sdk/build-tools/35.0.0/apksigner verify out/artemis-plus.apk && echo "OK: $(pwd)/out/artemis-plus.apk"
