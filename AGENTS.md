# AGENTS.md
Fork von Artemis (Moonlight-Android) mit eigenen Extras ("Artemis+" / "Deck Stream").
Zuerst lesen: `docs/HANDOFF.md` (Stand, Bauen, Regeln, offene Punkte), dann `docs/deck-pad/plan.md`.
Kurzregeln: eigener Code in `app/src/main/java/de/max/sessiondeck/`, Eingriffe in Artemis-Code klein und mit `// deck:` markiert, CRLF-Dateien nicht auf LF umschreiben, Tests: `./gradlew testArtemisDebugUnitTest --tests 'de.max.*'`.
