#!/usr/bin/env bash
# Starts the desktop interface.
set -e
cd "$(dirname "$0")"
JH=$(ls -d "$HOME"/jdk/jdk-2* "$HOME"/jdk/jdk-17* 2>/dev/null | head -1 || true)
CP="build/classes:$(cat build/classpath.txt)"
exec "$JH/bin/java" -cp "$CP" com.ryxo.ai.ui.Main "$@"
