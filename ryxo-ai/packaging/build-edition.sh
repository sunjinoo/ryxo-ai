#!/bin/bash
# Builds one edition's package from editions.json: the application minus the classes of capabilities that edition does
# not carry, its own Java runtime, and an edition.txt stamp. Nothing here relabels: a package whose jar matches another
# edition's jar is refused, and a kept class that still names a removed class fails the build.
#
# Usage: packaging/build-edition.sh <lite|max|infinity> [outdir]
set -e
cd "$(dirname "$0")/.."
EDITION="${1:?usage: packaging/build-edition.sh <lite|max|infinity> [outdir]}"
OUT="${2:-$PWD/dist}"
JH=$(ls -d "$HOME"/jdk/jdk-2* "$HOME"/jdk/jdk-17* 2>/dev/null | head -1 || true)
[ -n "$JH" ] || { echo "No JDK found"; exit 1; }
./build.sh
STAGE=$(mktemp -d)
trap 'rm -rf "$STAGE"' EXIT
APP="$STAGE/ryxo-ai-$EDITION"
mkdir -p "$APP/lib"
echo "edition $EDITION"
python3 packaging/edition_jar.py "$EDITION" build/classes "$APP"
cp "$HOME"/jfx/javafx-*-linux.jar "$HOME"/libs/*.jar "$APP/lib/"
"$JH/bin/jlink" --add-modules java.base,java.desktop,java.logging,java.net.http,java.xml,java.sql,jdk.crypto.ec,jdk.unsupported \
    --output "$APP/runtime" --strip-debug --no-man-pages --no-header-files
cat > "$APP/ryxo-ai" <<LAUNCH
#!/bin/bash
# Starts RYXO AI $EDITION. The runtime folder next to this script is the Java it needs.
cd "\${0%/*}" || exit 1
exec ./runtime/bin/java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "ryxo-ai.jar:lib/*" com.ryxo.ai.ui.Launcher "\$@"
LAUNCH
chmod +x "$APP/ryxo-ai"
mkdir -p "$OUT"
PACKED="$OUT/ryxo-ai-$EDITION-linux-x64.tar.gz"
UNPACKED=$(du -sb "$APP" | cut -f1)
tar -C "$STAGE" -czf "$PACKED" "ryxo-ai-$EDITION"
JAR_SHA=$(python3 - "$APP/ryxo-ai.jar" <<'FP'
import hashlib, sys, zipfile
h = hashlib.sha256()
with zipfile.ZipFile(sys.argv[1]) as z:
    for name in sorted(z.namelist()):
        h.update(name.encode())
        h.update(hashlib.sha256(z.read(name)).digest())
print(h.hexdigest())
FP
)
LEDGER="$OUT/edition-jars.txt"
if [ -f "$LEDGER" ]; then
  clash=$(awk -v sha="$JAR_SHA" -v ed="$EDITION" '$2==sha && $1!=ed {print $1}' "$LEDGER" | head -1)
  if [ -n "$clash" ]; then
    echo "  FAIL this jar is the same build as $clash's: an edition must not be a relabel of another"
    rm -f "$PACKED"
    exit 1
  fi
fi
grep -v "^$EDITION " "$LEDGER" 2>/dev/null > "$LEDGER.tmp" || true
echo "$EDITION $JAR_SHA" >> "$LEDGER.tmp"
mv "$LEDGER.tmp" "$LEDGER"
echo "package:  $PACKED"
echo "unpacked: $UNPACKED bytes"
echo "packed:   $(du -b "$PACKED" | cut -f1)"
echo "jar:      $JAR_SHA"
echo "sha256:   $(sha256sum "$PACKED" | cut -d' ' -f1)"
