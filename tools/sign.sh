#!/usr/bin/env bash
set -euo pipefail
# Sign locally. Never put the keystore or password in the repository.
: "${DIRECTLINK_KEYS:?Set DIRECTLINK_KEYS to the private signing directory}"
: "${APKSIGNER:=apksigner}"
unsigned=${1:-app/build/outputs/apk/release/app-release-unsigned.apk}
signed=${2:-DirectLink-v1.0-rc1.apk}
pin=5e9799d729111a51c2c7d1cb296a484e4c662940a568148f334b1fff6a8b940a
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
"$APKSIGNER" sign --ks "$DIRECTLINK_KEYS/directlink.p12" --ks-type PKCS12 \
  --ks-pass "file:$DIRECTLINK_KEYS/store.pass" --ks-key-alias directlink \
  --v4-signing-enabled false --out "$tmp/signed.apk" "$unsigned"
"$APKSIGNER" verify --verbose --print-certs "$tmp/signed.apk" | tee "$tmp/signers"
grep -Fq "certificate SHA-256 digest: $pin" "$tmp/signers"
cp "$tmp/signed.apk" "$signed"
sha256sum "$signed"
