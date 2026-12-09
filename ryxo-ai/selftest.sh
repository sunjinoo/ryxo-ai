#!/usr/bin/env bash
# Runs the headless self-test. Pass --network to include the tests that download a real model file.
set -e
cd "$(dirname "$0")"
JH=$(ls -d "$HOME"/jdk/jdk-2* "$HOME"/jdk/jdk-17* 2>/dev/null | head -1 || true)
if [ -z "${JH:-}" ] && [ -n "${JAVA_HOME:-}" ]; then JH="$JAVA_HOME"; fi
SEP=$(bash tools/cpsep.sh)
if [ ! -f build/test-classes/com/ryxo/ai/test/TestMain.class ]; then
  echo "the self-test classes are not built: run ./build.sh first" >&2
  exit 1
fi
CP="build/classes${SEP}build/test-classes${SEP}$(cat build/classpath.txt)"
# Named in the log so a classpath problem says which separator and how many entries it had.
echo "classpath: $(printf '%s' "$CP" | tr "$SEP" '\n' | wc -l | tr -d ' ') entries, separator '$SEP'"
# The classpath goes to java in an argument file for the same reason it goes to javac that way.
printf -- '-cp\n%s\n-Dfile.encoding=UTF-8\n-Dstdout.encoding=UTF-8\ncom.ryxo.ai.test.TestMain\n' "$CP" > build/selftest.args
JOPTS="-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8"
"$JH/bin/java" @build/selftest.args "$@"

# No resource may download from a moving branch: every model or component url pins a revision or a release tag.
if grep -q '/resolve/main/' app/resources/models.json app/resources/runtimes.json; then
  echo "  FAIL a download url still points at a moving branch"
  exit 1
fi
echo "  ok download urls are pinned"

# The register's counts are computed from its records, so the document cannot drift from them unnoticed.
if command -v python3 >/dev/null 2>&1; then
  if python3 tools/register.py --check >/dev/null; then
    echo "  ok the feature register matches its records"
  else
    echo "  FAIL the feature register is stale: run python3 tools/register.py"
    exit 1
  fi
fi

# The AI component manifest the site and the installer share is generated, so it cannot drift from its sources.
if command -v python3 >/dev/null 2>&1; then
  if python3 tools/build-manifest.py --check >/dev/null; then
    echo "  ok the AI component manifest matches its records"
  else
    echo "  FAIL the AI component manifest is stale: run python3 tools/build-manifest.py"
    exit 1
  fi
fi
