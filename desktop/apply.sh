#!/usr/bin/env bash
# Spielt unsere Änderungen auf einen Nightjar-Stand: apply.sh <Ordner mit Nightjar>
# Der Stand muss der aus nightjar.pin sein.
set -euo pipefail
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
cd "$1"
want=$(sed -n 's/^commit=//p' "$here/nightjar.pin" | tr -d '\r')
[[ $(git rev-parse HEAD) == "$want" ]] || { echo "Nightjar steht nicht auf $want" >&2; exit 1; }
for patch in "$here"/patches/*.patch; do
	git apply --binary --whitespace=nowarn --index "$patch"
done
echo "Artemis+ $(ls "$here"/patches | wc -l) Patches auf $want"
