#!/usr/bin/env bash
# End-to-end engine check: runtime + model + a real reply. Uses a temporary data folder unless given one.
set -e
cd "$(dirname "$0")"
JH=$(ls -d "$HOME"/jdk/jdk-2* "$HOME"/jdk/jdk-17* 2>/dev/null | head -1 || true)
CP="build/classes$(bash tools/cpsep.sh)$(cat build/classpath.txt)"
JOPTS="-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8"
exec "$JH/bin/java" $JOPTS -cp "$CP" com.ryxo.ai.test.EngineSmoke "$@"
