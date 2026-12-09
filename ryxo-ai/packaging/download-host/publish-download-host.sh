#!/bin/bash
# Stages the AI download host exactly as it is published, checks every byte against the table below, writes the page
# and VERSION.txt, and only uploads when --deploy is given.
#
# The table is the contract: if a package is rebuilt and these values no longer match, this script refuses and prints
# both sets of numbers, so the publish set is updated deliberately and never by accident.
#
# Usage:
#   packaging/download-host/publish-download-host.sh                 stage and verify into /tmp/publish-ai, no upload
#   packaging/download-host/publish-download-host.sh --deploy        stage, verify, then upload
#   RYXO_CERT=/path/ryxo-release.crt ...                             the public certificate (never the key)
#   RYXO_SURGE_CREDS=/path/to/dir ...                                a directory holding "username" and "password"
#                                                                    files; read by surge login, never printed
set -e
cd "$(dirname "$0")/../.."
ROOT=$PWD
STAGE=${STAGE:-/tmp/publish-ai}
CERT=${RYXO_CERT:-$HOME/ryxo-release-keys/ryxo-release.crt}
DOMAIN=ryxo-ai-downloads.surge.sh
DEPLOY=0
[ "${1:-}" = "--deploy" ] && DEPLOY=1

# name  size  sha256  source
TABLE="
ryxo-ai-lite-linux-x64.tar.gz|41541991|ed27ccb8b6195432313f7a31595339a54ba284acf9ac508457b5e20887a0e0fe|dist
ryxo-ai-max-linux-x64.tar.gz|41570219|9ae3ef834ea03ba9d6396e8b60c2301b0b991f3768a8cd13e1060bcceceae587|dist
ryxo-ai-infinity-linux-x64.tar.gz|41612987|473f4ad66a08cef916c81bd4d0f613a722f8580d585e67dc9a0998c39de8a955|dist
ryxo-ai-lite-linux-x64.tar.gz.sig|384|7f0ed82ec06148e1e66d69b8f07a3ad2d6f5d0f364966cba034f39706b9203f0|dist
ryxo-ai-max-linux-x64.tar.gz.sig|384|08c74b25f6c3d7ba57c75d1ae9a6d00166aaeff6000e352126b2adb6ad899edb|dist
ryxo-ai-infinity-linux-x64.tar.gz.sig|384|c5b4f927a9507e57effcd5f699124c266dab435be8b2b82b4336ccff0f077f00|dist
ryxo-ai-lite-linux-x64-components.sha256|9966|8a44904b35ea2a234908261b5d39edf8c7176e7cd0bbefc1339dd057a7d5e648|dist
ryxo-ai-max-linux-x64-components.sha256|9877|3b850ff5a53f34997d1563f88ba0281f76143e58af3b11990b421be04c978bd8|dist
ryxo-ai-infinity-linux-x64-components.sha256|10322|84e077acf3b9eec0f09f2f139311f54ba4ea2208e8427f9ff1b5da380e4a02f4|dist
SHA256SUMS|291|ad6434b823dfa434f45d2c2962ee91ff2deb8f8dcc59770a96fc5513b168c764|dist
ai-components.json|29726|802d76601fb340af1f47a44d132aa248c993b96f626c983786e02eb333496e05|packaging
ryxo-release.crt|1635|8b099fd33672f6100b21b704ad27f6ab528ef2771582885b84478ad6d47fd67e|cert
"

rm -rf "$STAGE"
mkdir -p "$STAGE"
FAIL=0
echo "staging into $STAGE"
printf '%s\n' "$TABLE" | while IFS='|' read -r name size sha src; do
  [ -z "$name" ] && continue
  case "$src" in
    dist) from="$ROOT/dist/$name" ;;
    packaging) from="$ROOT/packaging/$name" ;;
    cert) from="$CERT" ;;
  esac
  if [ ! -f "$from" ]; then echo "  MISSING $name (looked in $from)"; echo fail >> "$STAGE/.failed"; continue; fi
  cp "$from" "$STAGE/$name"
  got_size=$(stat -c%s "$STAGE/$name")
  got_sha=$(sha256sum "$STAGE/$name" | cut -d' ' -f1)
  if [ "$got_size" != "$size" ] || [ "$got_sha" != "$sha" ]; then
    echo "  MISMATCH $name"
    echo "    expected $size bytes $sha"
    echo "    found    $got_size bytes $got_sha"
    echo "    if this build is meant to replace the published one, update the table in this script on purpose"
    echo fail >> "$STAGE/.failed"
  else
    echo "  ok $name  $size bytes  $sha"
  fi
done
[ -f "$STAGE/.failed" ] && { rm -f "$STAGE/.failed"; echo "staging refused: nothing uploaded"; exit 1; }

cp "$ROOT/packaging/download-host/VERSION.txt" "$STAGE/VERSION.txt"
{
  echo '<!doctype html>'
  echo '<html lang="en" dir="ltr"><head><meta charset="utf-8"><title>RYXO AI downloads</title>'
  echo '<meta name="viewport" content="width=device-width,initial-scale=1">'
  echo '<style>body{font-family:system-ui,sans-serif;max-width:52rem;margin:2rem auto;padding:0 1rem;line-height:1.5;color:#1b1b22;background:#fafafc}code{background:#eee;padding:.1rem .25rem;border-radius:.2rem}td,th{padding:.35rem .6rem;border-bottom:1px solid #ddd;text-align:left;font-size:.92rem}table{border-collapse:collapse;width:100%}h1{font-size:1.5rem}.dim{color:#666;font-size:.9rem}</style></head><body>'
  echo '<h1>RYXO AI 1.0.0 downloads</h1>'
  echo '<p>Linux x64. Each package carries its own Java runtime. Version and verification details: <a href="VERSION.txt">VERSION.txt</a>.</p>'
  echo '<table><tr><th>File</th><th>Bytes</th><th>SHA-256</th></tr>'
  printf '%s\n' "$TABLE" | while IFS='|' read -r name size sha src; do
    [ -z "$name" ] && continue
    echo "<tr><td><a href=\"$name\">$name</a></td><td>$size</td><td><code>$sha</code></td></tr>"
  done
  echo '</table>'
  echo '<p class="dim">Each archive has a detached RSA-3072 SHA-256 signature (<code>.sig</code>). The certificate, <code>ryxo-release.crt</code>, is self-signed for internal verification: a valid signature proves the archive is the one this key signed and that nothing inside changed. It does not make the publisher publicly trusted.</p>'
  echo '<p class="dim">Verify: <code>openssl x509 -in ryxo-release.crt -pubkey -noout &gt; ryxo-release.pub</code>, then <code>openssl dgst -sha256 -verify ryxo-release.pub -signature &lt;archive&gt;.sig &lt;archive&gt;</code>. Check every file inside an archive with <code>sha256sum -c &lt;archive-stem&gt;-components.sha256</code> after unpacking.</p>'
  echo '</body></html>'
} > "$STAGE/index.html"

echo "staged $(ls -1 "$STAGE" | wc -l | tr -d ' ') files in $STAGE"
[ "$DEPLOY" = "1" ] || { echo "not uploading: pass --deploy to publish to $DOMAIN"; exit 0; }

# Upload. The credentials are read by surge login from files, never printed, never passed on the command line.
CREDS=${RYXO_SURGE_CREDS:-}
if [ -z "$CREDS" ] || [ ! -f "$CREDS/username" ] || [ ! -f "$CREDS/password" ]; then
  echo "no surge credentials at ${CREDS:-<unset>}: nothing uploaded" >&2
  exit 1
fi
cd "$STAGE"
printf '%s\n%s\n' "$(cat "$CREDS/username")" "$(cat "$CREDS/password")" \
  | timeout 120 script -qec "npx --yes surge login" /dev/null > /tmp/ryxo-surge-login.log 2>&1
if ! grep -q 'Logged in' /tmp/ryxo-surge-login.log; then
  echo "surge login did not succeed; see /tmp/ryxo-surge-login.log (no credentials are written there)" >&2
  exit 1
fi
timeout 600 script -qec "npx --yes surge . $DOMAIN" /dev/null > /tmp/ryxo-surge-deploy.log 2>&1
tail -4 /tmp/ryxo-surge-deploy.log
