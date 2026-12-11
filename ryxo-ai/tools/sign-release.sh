#!/bin/bash
# Signs every RYXO AI archive in a dist folder, and writes the sums beside them.
#
# Same pattern as the Desktop cutter: a tar.gz or a zip has no slot for a signature, so the signature is detached -
# openssl dgst -sha256 -sign - and verified here before the command finishes. The key is self-signed and lives outside
# the repository, so this proves the archive is the one this key signed and that nothing inside changed; it does not
# make the publisher publicly trusted. Every file inside each archive is hashed too, so a person can check the parts
# after unpacking, before running anything.
#
# Usage: tools/sign-release.sh <dist-dir>
set -e
cd "$(dirname "$0")/.."
DIST="${1:?usage: sign-release.sh <dist-dir>}"
KEYS="${KEYS:-$HOME/ryxo-release-keys}"
KEY="$KEYS/ryxo-ai-release.key"
CRT="$KEYS/ryxo-ai-release.crt"
if [ ! -f "$KEY" ] || [ ! -f "$CRT" ]; then
  mkdir -p "$KEYS"; chmod 700 "$KEYS"
  openssl req -x509 -newkey rsa:3072 -sha256 -days 3650 -nodes -keyout "$KEY" -out "$CRT" \
    -subj "/CN=RYXO AI release (self-signed, internal verification only)/O=RYXO AI" \
    -addext "basicConstraints=critical,CA:FALSE" >/dev/null 2>&1
  chmod 600 "$KEY"
  echo "made a new self-signed release key in $KEYS"
fi
openssl x509 -in "$CRT" -pubkey -noout > "$KEYS/ryxo-ai-release.pub"
: > "$DIST/SHA256SUMS"
for archive in "$DIST"/ryxo-ai-*.tar.gz "$DIST"/ryxo-ai-*.zip; do
  [ -f "$archive" ] || continue
  name=$(basename "$archive")
  sha=$(sha256sum "$archive" | cut -d' ' -f1)
  size=$(stat -c%s "$archive")
  openssl dgst -sha256 -sign "$KEY" -out "$archive.sig" "$archive"
  openssl dgst -sha256 -verify "$KEYS/ryxo-ai-release.pub" -signature "$archive.sig" "$archive" >/dev/null
  echo "$sha  $name" >> "$DIST/SHA256SUMS"
  WORK=$(mktemp -d)
  case "$name" in
    *.tar.gz) tar -C "$WORK" -xzf "$archive" ;;
    *.zip)    unzip -q "$archive" -d "$WORK" ;;
  esac
  ( cd "$WORK" && find . -type f -print0 | sort -z | xargs -0 sha256sum ) > "$DIST/${name%.*}-components.sha256"
  rm -rf "$WORK"
  echo "$name  $size bytes  sha256 $sha  signature verified"
done
openssl x509 -in "$CRT" -noout -fingerprint -sha256 | sed 's/^/certificate: /'
