#!/bin/sh
# Builds the APK for a release, signed with the shared key: ./release.sh [output folder]
# lineage.bin proves that this key follows the one used up to 0.4, so phones with such a version can update directly.
set -eu
cd "$(dirname "$0")"
keys="${ZYKLOP_SIGNING:-$HOME/zyklop-signing}"; out="${1:-build/release}"
[ -f "$keys/signing.properties" ] && [ -f "$keys/lineage.bin" ] || { echo "Shared key not found in $keys" >&2; exit 1; }
get() { sed -n "s/^$1=//p" "$keys/signing.properties"; }
sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
signer=$(ls "$sdk"/build-tools/*/apksigner | sort -V | tail -1)
./gradlew :core:test :app:assembleRelease -q --console=plain
version=$(sed -n 's/.*versionName = "\([^"]*\)".*/\1/p' app/build.gradle.kts)
mkdir -p "$out"; apk="$out/zyklop-darts-$version.apk"
ZYKLOP_PW=$(get password); export ZYKLOP_PW
"$signer" sign --ks "$keys/$(get storeFile)" --ks-key-alias "$(get keyAlias)" --ks-pass env:ZYKLOP_PW --lineage "$keys/lineage.bin" --rotation-min-sdk-version 28 \
  --min-sdk-version 29 --v1-signing-enabled false --v2-signing-enabled false --v3-signing-enabled true --v4-signing-enabled false \
  --out "$apk" app/build/outputs/apk/release/app-release.apk
"$signer" verify --min-sdk-version 29 --print-certs "$apk" | grep 'SHA-256 digest' | head -1
(cd "$out" && shasum -a 256 "$(basename "$apk")" > "$(basename "$apk").sha256")
echo "$apk"
