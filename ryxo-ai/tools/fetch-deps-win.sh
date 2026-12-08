#!/usr/bin/env bash
# Fetches the pinned jars RYXO AI builds against on Windows, and checks every SHA-256.
# Same jars as tools/fetch-deps.sh except the three JavaFX ones, which carry the Windows natives.
# Nothing here ships inside RYXO AI: the jars are build-time dependencies only.
set -e
JFX="${JFX:-$HOME/jfx}"
LIBS="${LIBS:-$HOME/libs}"
mkdir -p "$JFX" "$LIBS"
MVN=https://repo1.maven.org/maven2
get() { # url dest expected-sha256
  local url="$1" dest="$2" want="$3"
  if [ -f "$dest" ] && [ "$(sha256sum "$dest" | cut -d' ' -f1)" = "$want" ]; then
    echo "have $(basename "$dest")"
    return
  fi
  curl -fsSL -o "$dest" "$url"
  local got
  got=$(sha256sum "$dest" | cut -d' ' -f1)
  if [ "$got" != "$want" ]; then
    echo "checksum mismatch for $(basename "$dest"): got $got expected $want" >&2
    rm -f "$dest"
    exit 1
  fi
  echo "fetched $(basename "$dest")"
}
get "$MVN/org/openjfx/javafx-base/17.0.13/javafx-base-17.0.13-win.jar" "$JFX/javafx-base-17.0.13-win.jar" "1ccbe73d5befc10e5adfaddf2770dead75529e5db0ec30194aace7169e5f0a0a"
get "$MVN/org/openjfx/javafx-graphics/17.0.13/javafx-graphics-17.0.13-win.jar" "$JFX/javafx-graphics-17.0.13-win.jar" "d768e21e142255bbab461534efd8f686911361458fcf9d0271f0d3b1c3b41617"
get "$MVN/org/openjfx/javafx-controls/17.0.13/javafx-controls-17.0.13-win.jar" "$JFX/javafx-controls-17.0.13-win.jar" "a613e11939cca9f17490df72144ee67c070f3da5d3ca741f0a925bd4665f8d0b"
get "$MVN/org/apache/pdfbox/pdfbox/2.0.31/pdfbox-2.0.31.jar" "$LIBS/pdfbox-2.0.31.jar" "8a8d10b41961e69ffb8b7f6aa8936d34b96a8854aaf47a8cc081f4289120cef3"
get "$MVN/org/apache/pdfbox/fontbox/2.0.31/fontbox-2.0.31.jar" "$LIBS/fontbox-2.0.31.jar" "0d36d14d3a43fd7a7d8d84d317ed8201b9d16fcba75b27e54f6f39775348c032"
echo "dependencies ready in $JFX and $LIBS"
