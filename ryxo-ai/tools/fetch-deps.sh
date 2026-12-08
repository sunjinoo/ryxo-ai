#!/usr/bin/env bash
# Fetches the pinned third-party jars RYXO AI builds against, and checks every SHA-256.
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
get "$MVN/org/openjfx/javafx-base/17.0.13/javafx-base-17.0.13-linux.jar" "$JFX/javafx-base-17.0.13-linux.jar" "11da93e4b66aa21703ddcd4a696d0fc45ccec3c39cf4fc9d95fee0da3c9b0749"
get "$MVN/org/openjfx/javafx-graphics/17.0.13/javafx-graphics-17.0.13-linux.jar" "$JFX/javafx-graphics-17.0.13-linux.jar" "4a2a32f69962957e45a61a893fd9ab6970e586d51551a199a97e811085ade4f5"
get "$MVN/org/openjfx/javafx-controls/17.0.13/javafx-controls-17.0.13-linux.jar" "$JFX/javafx-controls-17.0.13-linux.jar" "f59137f435ba7699291485915318eb30f9050a6f057eec9406a370779c0051d3"
get "$MVN/org/apache/pdfbox/pdfbox/2.0.31/pdfbox-2.0.31.jar" "$LIBS/pdfbox-2.0.31.jar" "8a8d10b41961e69ffb8b7f6aa8936d34b96a8854aaf47a8cc081f4289120cef3"
get "$MVN/org/apache/pdfbox/fontbox/2.0.31/fontbox-2.0.31.jar" "$LIBS/fontbox-2.0.31.jar" "0d36d14d3a43fd7a7d8d84d317ed8201b9d16fcba75b27e54f6f39775348c032"
echo "dependencies ready in $JFX and $LIBS"
