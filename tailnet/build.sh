#!/usr/bin/env bash
# Builds libtailnet.so (Tailscale inside Artemis+) into the app. Only needed after changes in
# this directory or for a newer Tailscale version; the result lies in app/src/main/jniLibs.
# Needs Go >= 1.27.4 and the Android NDK:  ANDROID_NDK_HOME=~/Android/Sdk/ndk/27.0.12077973 ./build.sh
set -euo pipefail
cd "$(dirname "$0")"
. ./tags.sh
bin=$(echo "${ANDROID_NDK_HOME:?path to the NDK}"/toolchains/llvm/prebuilt/*/bin)
out=../app/src/main/jniLibs/arm64-v8a/libtailnet.so
CGO_ENABLED=1 GOOS=android GOARCH=arm64 CC="$bin/aarch64-linux-android21-clang" \
  go build -buildmode=c-shared -trimpath -tags "$TAGS" \
  -ldflags "-s -w -extldflags '-Wl,-soname,libtailnet.so -Wl,-z,max-page-size=16384'" -o "$out" ./lib
rm -f "${out%.so}.h"
ls -l "$out"
