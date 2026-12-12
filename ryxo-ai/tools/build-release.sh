#!/bin/bash
# Cuts one edition's release package for one platform, from editions.json, with a build record inside it.
#
# The jar is assembled per edition by packaging/edition_jar.py, which removes that edition's capability classes and
# refuses to ship a kept class that names a removed one. The record (BUILD.txt) names the source commit, the model
# level the edition installs - read from the same field the installer and the Models page read - the quantisation, the
# exact files the installer will download, and what has actually been measured.
#
# Usage: tools/build-release.sh <lite|max|infinity> <linux|windows> [outdir]
set -e
cd "$(dirname "$0")/.."
EDITION="${1:?usage: build-release.sh <lite|max|infinity> <linux|windows> [outdir]}"
PLATFORM="${2:?usage: build-release.sh <lite|max|infinity> <linux|windows> [outdir]}"
OUT="${3:-$PWD/dist}"
JH="$HOME/jdk"
[ -x "$JH/bin/jlink" ] || { echo "no JDK at $JH"; exit 1; }
./build.sh > /tmp/build-release.log 2>&1 || { tail -5 /tmp/build-release.log; exit 1; }

COMMIT=$(git rev-parse HEAD)
DIRTY=$(git status --porcelain | head -1)
[ -z "$DIRTY" ] && TREE="clean" || TREE="DIRTY: $(git status --porcelain | wc -l) file(s) modified"
STAMP=$(date -u +%Y-%m-%dT%H:%M:%SZ)

FACTS=$(python3 - "$EDITION" <<'PY'
import json, sys
edition = sys.argv[1]
editions = json.load(open("app/resources/editions.json", encoding="utf-8"))["editions"]
models = json.load(open("app/resources/models.json", encoding="utf-8"))["models"]
level = next(e for e in editions if e["id"] == edition)["model_level"]
spec = next(m for m in models if m["level"] == level)
total = sum(f["bytes"] for f in spec["files"])
proven = {
    "compact": "measured: installed and answered on a 2 GB Linux machine",
    "standard": "measured on Windows: 6.60 tokens/s, 7.36 GB resident, answered",
    "large": "measured on Windows: 5.43 tokens/s, 5.74 GB resident, answered",
}
note = proven.get(level, "NOT PROVEN: this level has never been loaded by this build")
print("\t".join([level, spec["name"], spec.get("quantization", ""), str(total),
                 ", ".join(f["name"] for f in spec["files"]), note]))
PY
)
LEVEL=$(printf '%s' "$FACTS" | cut -f1)
MODEL=$(printf '%s' "$FACTS" | cut -f2)
QUANT=$(printf '%s' "$FACTS" | cut -f3)
BYTES=$(printf '%s' "$FACTS" | cut -f4)
FILES=$(printf '%s' "$FACTS" | cut -f5)
NOTE=$(printf '%s' "$FACTS" | cut -f6)

STAGE=$(mktemp -d)
trap 'rm -rf "$STAGE"' EXIT
APP="$STAGE/ryxo-ai-$EDITION"
mkdir -p "$APP/lib"
echo "== $EDITION / $PLATFORM"
python3 packaging/edition_jar.py "$EDITION" build/classes "$APP"

if [ "$PLATFORM" = "linux" ]; then
  cp "$HOME"/jfx/javafx-*-linux.jar "$HOME"/libs/*.jar "$APP/lib/"
  "$JH/bin/jlink" --add-modules java.base,java.desktop,java.logging,java.net.http,java.xml,java.sql,jdk.crypto.ec,jdk.unsupported \
      --output "$APP/runtime" --strip-debug --no-man-pages --no-header-files
  cat > "$APP/ryxo-ai" <<'LAUNCH'
#!/bin/bash
# Starts RYXO AI. The runtime folder next to this script is the Java it needs; nothing is installed system-wide.
cd "${0%/*}" || exit 1
exec ./runtime/bin/java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "ryxo-ai.jar:lib/*" com.ryxo.ai.ui.Launcher "$@"
LAUNCH
  chmod +x "$APP/ryxo-ai"
  ARCHIVE="$OUT/ryxo-ai-$EDITION-linux-x64.tar.gz"
else
  WIN="$HOME/wincross"
  mkdir -p "$WIN/jfx"
  if [ ! -d "$WIN/jdk/jmods" ]; then
    echo "  fetching the Windows JDK once (its jmods are what jlink needs to cross-link)"
    curl -sSL --max-time 110 -o "$WIN/jdk.zip" \
      'https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jdk/hotspot/normal/eclipse'
    mkdir -p "$WIN/jdk" && unzip -q -o "$WIN/jdk.zip" -d "$WIN/jdkx" && \
      mv "$WIN/jdkx"/*/* "$WIN/jdk/" 2>/dev/null || true
  fi
  for m in base graphics controls; do
    f="$WIN/jfx/javafx-$m-17.0.13-win.jar"
    [ -f "$f" ] || curl -sSL --max-time 60 -o "$f" \
      "https://repo1.maven.org/maven2/org/openjfx/javafx-$m/17.0.13/javafx-$m-17.0.13-win.jar"
  done
  cp "$WIN"/jfx/*.jar "$HOME"/libs/*.jar "$APP/lib/"
  "$JH/bin/jlink" --module-path "$WIN/jdk/jmods" \
      --add-modules java.base,java.desktop,java.logging,java.net.http,java.xml,java.sql,jdk.crypto.ec,jdk.unsupported \
      --output "$APP/runtime" --strip-debug --no-man-pages --no-header-files
  printf '@echo off\r\nrem Starts RYXO AI. The runtime folder next to this file is the Java it needs.\r\ncd /d "%%~dp0"\r\nstart "" "runtime\\bin\\javaw.exe" -Dfile.encoding=UTF-8 -cp "ryxo-ai.jar;lib/*" com.ryxo.ai.ui.Launcher\r\n' > "$APP/ryxo-ai.bat"
  ARCHIVE="$OUT/ryxo-ai-$EDITION-windows-x64.zip"
fi

JAR_SHA=$(sha256sum "$APP/ryxo-ai.jar" | cut -d' ' -f1)
cat > "$APP/BUILD.txt" <<REC
RYXO AI build record

product            RYXO AI
edition            $EDITION
platform           $PLATFORM
release_tag        ${RYXO_RELEASE_TAG:-unspecified}
source_commit      $COMMIT
working_tree       $TREE
built_at_utc       $STAMP
jar_sha256         $JAR_SHA
java_runtime       $(grep -o '"[0-9][^"]*"' "$APP/runtime/release" | head -1 | tr -d '"')

model_level        $LEVEL
model              $MODEL
model_quantisation $QUANT
model_bytes        $BYTES
model_files        $FILES
model_delivery     downloaded at setup by the installer, not inside this archive
model_proven       $NOTE

capabilities       see edition.json next to this file: what is in this build, what was removed by code,
                   and what is switched off by data only

This record names what this package is. It is not a claim that the product is finished: the capabilities listed in
edition.json as removed or switched off are exactly the ones this edition does not have.
REC

# The release this package belongs to, in a file the About panel can read. A folder named nothing in particular
# should still be able to say which download it came from.
printf '%s\n' "${RYXO_RELEASE_TAG:-unspecified}" > "$APP/release.txt"

mkdir -p "$OUT"
if [ "$PLATFORM" = "linux" ]; then
  tar --sort=name --mtime=@0 --owner=0 --group=0 --numeric-owner -C "$STAGE" -cf - "ryxo-ai-$EDITION" \
    | gzip -n -9 > "$ARCHIVE"
else
  ( cd "$STAGE" && zip -qr -X "$ARCHIVE" "ryxo-ai-$EDITION" )
fi
echo "  package: $ARCHIVE"
echo "  packed:  $(stat -c%s "$ARCHIVE") bytes"
echo "  sha256:  $(sha256sum "$ARCHIVE" | cut -d' ' -f1)"
echo "  jar:     $JAR_SHA"
echo "  level:   $LEVEL ($MODEL $QUANT, $BYTES bytes, downloaded at setup)"
echo "  files:   $FILES"
echo "  commit:  $COMMIT ($TREE)"
