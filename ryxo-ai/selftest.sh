#!/usr/bin/env bash
# Runs the headless self-test. Pass --network to include the tests that download a real model file.
set -e
cd "$(dirname "$0")"
JH=$(ls -d "$HOME"/jdk/jdk-2* "$HOME"/jdk/jdk-17* 2>/dev/null | head -1 || true)
CP="build/classes:$(cat build/classpath.txt)"
JOPTS="-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8"
"$JH/bin/java" $JOPTS -cp "$CP" com.ryxo.ai.test.TestMain "$@"
