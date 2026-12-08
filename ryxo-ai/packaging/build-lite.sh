#!/bin/bash
# Builds the Lite application package: the app, the JavaFX and PDFBox jars it needs, and a Java runtime of its own,
# so the machine it lands on needs nothing installed. The model is not in here on purpose: the installer acquires
# components during setup, and the spec says the large model is not bundled by default.
#
# Usage: packaging/build-lite.sh [outdir]
# Writes <outdir>/ryxo-ai-lite-linux-x64.tar.gz and prints its size and checksum.
set -e
cd "$(dirname "$0")/.."
OUT="${1:-$PWD/dist}"
JH=$(ls -d "$HOME"/jdk/jdk-2* "$HOME"/jdk/jdk-17* 2>/dev/null | head -1 || true)
[ -n "$JH" ] || { echo "No JDK found"; exit 1; }
./build.sh
STAGE=$(mktemp -d)
APP="$STAGE/ryxo-ai-lite"
mkdir -p "$APP/lib"
cp build/ryxo-ai.jar "$APP/"
cp "$HOME"/jfx/javafx-*-linux.jar "$HOME"/libs/*.jar "$APP/lib/"
# jdk.unsupported is not optional: JavaFX's renderer calls sun.misc.Unsafe and dies without it.
"$JH/bin/jlink" --add-modules java.base,java.desktop,java.logging,java.net.http,java.xml,java.sql,jdk.crypto.ec,jdk.unsupported \
    --output "$APP/runtime" --strip-debug --no-man-pages --no-header-files
cat > "$APP/ryxo-ai" <<'LAUNCH'
#!/bin/bash
# Starts RYXO AI Lite. The runtime folder next to this script is the Java it needs.
# No dirname here on purpose: this has to work on a machine with nothing on PATH.
cd "${0%/*}" || exit 1
exec ./runtime/bin/java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "ryxo-ai.jar:lib/*" com.ryxo.ai.ui.Launcher "$@"
LAUNCH
chmod +x "$APP/ryxo-ai"
mkdir -p "$OUT"
UNPACKED=$(du -sb "$APP" | cut -f1)
tar -C "$STAGE" -czf "$OUT/ryxo-ai-lite-linux-x64.tar.gz" ryxo-ai-lite
rm -rf "$STAGE"
echo "package:  $OUT/ryxo-ai-lite-linux-x64.tar.gz"
echo "unpacked: $UNPACKED bytes"
echo "packed:   $(du -b "$OUT/ryxo-ai-lite-linux-x64.tar.gz" | cut -f1)"
echo "sha256:  $(sha256sum "$OUT/ryxo-ai-lite-linux-x64.tar.gz" | cut -d' ' -f1)"
