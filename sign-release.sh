#!/usr/bin/env bash
# Signs a release APK with Librecord's private key: ./sign-release.sh in.apk out.apk
#
# Gradle signs with the public test key in this repo, which anyone can use. This replaces that
# signature. signing-lineage.bin proves the new key took over from the test key, so installed copies
# update without reinstalling. It holds only public certificates.
#
# The key is read from SIGNING_KEY and SIGNING_PASSWORD_FILE, or from ~/.local/share/librecord-signing.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
key="${SIGNING_KEY:-$HOME/.local/share/librecord-signing/release.p12}"
pass="${SIGNING_PASSWORD_FILE:-$HOME/.local/share/librecord-signing/password}"
signer="${APKSIGNER:-apksigner}"
# Android 10 and up (our minSdk) reads v3 signatures, the kind that can carry the change of key.
"$signer" sign --ks "$key" --ks-key-alias librecord --ks-pass "file:$pass" \
  --lineage "$here/app/signing-lineage.bin" --min-sdk-version 29 --rotation-min-sdk-version 28 \
  --v1-signing-enabled false --v2-signing-enabled false --v3-signing-enabled true --v4-signing-enabled false \
  --out "$2" "$1"
certs="$("$signer" verify --min-sdk-version 29 --print-certs "$2")"
echo "$certs"
grep -q "CN=Librecord" <<< "$certs"
