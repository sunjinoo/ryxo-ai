#!/usr/bin/env bash
# Builds RYXO AI. Needs a JDK 17 or newer, the JavaFX 17 jars and PDFBox.
# Run tools/fetch-deps.sh once to put the jars in $HOME/jfx and $HOME/libs.
set -e
cd "$(dirname "$0")"
if [ -z "${JH:-}" ]; then
  JH=$(ls -d "$HOME"/jdk/jdk-2* "$HOME"/jdk/jdk-17* 2>/dev/null | head -1 || true)
fi
if [ -z "${JH:-}" ] && [ -n "${JAVA_HOME:-}" ]; then JH="$JAVA_HOME"; fi
if [ -z "${JH:-}" ]; then echo "No JDK found. Set JH=/path/to/jdk"; exit 1; fi
JFX="${JFX:-$HOME/jfx}"
LIBS="${LIBS:-$HOME/libs}"
FXCP=$((ls "$JFX"/javafx-*-linux.jar "$JFX"/javafx-*-win.jar 2>/dev/null || true) | tr '\n' ':')
if [ -z "$FXCP" ]; then echo "JavaFX jars not found in $JFX (run tools/fetch-deps.sh)"; exit 1; fi
CP="$FXCP$(ls "$LIBS"/*.jar 2>/dev/null | tr '\n' ':')"
rm -rf build/classes && mkdir -p build/classes
find app/src/main/java -name '*.java' > build/sources.txt
"$JH/bin/javac" --release 17 -encoding UTF-8 -cp "$CP" -d build/classes @build/sources.txt
cp -r app/resources/* build/classes/
printf '%s' "$CP" > build/classpath.txt
# The self-test is a development tool, not part of the product: it leaves the jar so the shipped application carries
# no test code, and the jar stops pulling in what only the tests need (an http server, for one).
rm -rf build/test-classes && mkdir -p build/test-classes/com/ryxo/ai
if [ -d build/classes/com/ryxo/ai/test ]; then mv build/classes/com/ryxo/ai/test build/test-classes/com/ryxo/ai/; fi
"$JH/bin/jar" --create --file build/ryxo-ai.jar --main-class com.ryxo.ai.ui.Launcher -C build/classes .
echo "built build/ryxo-ai.jar with $(wc -l < build/sources.txt) source files"
