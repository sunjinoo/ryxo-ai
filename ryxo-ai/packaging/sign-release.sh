#!/bin/bash
# Signs the built packages with the local release key, at zero cost.
#
# The key and its self-signed certificate live outside this repository (KEYS defaults to $HOME/ryxo-release-keys) and
# are never copied into the tree, the site, the installers, the downloads or version control. A tar.gz has no slot for
# a signature, so the signature is a detached one next to each archive: openssl dgst -sha256 -sign. It proves the
# archive is the one this key signed and that nothing inside changed. It does NOT make the publisher publicly trusted:
# the certificate is self-signed for internal verification, so a stranger has to be given the public certificate
# separately before they can check it. Every component inside each archive also gets its own SHA-256, so a file can be
# checked after unpacking, before it is run.
#
# Usage: packaging/sign-release.sh [dist-dir]
set -e
cd "$(dirname "$0")/.."
DIST="${1:-$PWD/dist}"
KEYS="${KEYS:-$HOME/ryxo-release-keys}"
KEY="$KEYS/ryxo-release.key"
CRT="$KEYS/ryxo-release.crt"
if [ ! -f "$KEY" ] || [ ! -f "$CRT" ]; then
  mkdir -p "$KEYS"
  chmod 700 "$KEYS"
  openssl req -x509 -newkey rsa:3072 -sha256 -days 3650 -nodes \
    -keyout "$KEY" -out "$CRT" \
    -subj "/CN=RYXO AI release (self-signed, internal verification only)/O=RYXO AI" \
    -addext "basicConstraints=critical,CA:FALSE" >/dev/null 2>&1
  chmod 600 "$KEY"
  echo "made a new self-signed release key in $KEYS"
fi
: > "$DIST/SHA256SUMS"
for archive in "$DIST"/ryxo-ai-*-linux-x64.tar.gz; do
  name=$(basename "$archive")
  sha=$(sha256sum "$archive" | cut -d' ' -f1)
  size=$(stat -c%s "$archive")
  openssl dgst -sha256 -sign "$KEY" -out "$archive.sig" "$archive"
  openssl x509 -in "$CRT" -pubkey -noout > "$KEYS/ryxo-release.pub"
  openssl dgst -sha256 -verify "$KEYS/ryxo-release.pub" -signature "$archive.sig" "$archive" >/dev/null
  echo "$sha  $name" >> "$DIST/SHA256SUMS"
  # every component inside the archive, measured from the unpacked bytes
  WORK=$(mktemp -d)
  tar -C "$WORK" -xzf "$archive"
  ( cd "$WORK" && find . -type f ! -name 'components.sha256' -print0 | sort -z | xargs -0 sha256sum ) \
    > "$DIST/${name%.tar.gz}-components.sha256"
  rm -rf "$WORK"
  echo "$name  $size bytes  sha256 $sha  signature verified against the self-signed certificate"
done
openssl x509 -in "$CRT" -noout -subject -fingerprint -sha256 | sed 's/^/certificate: /'
