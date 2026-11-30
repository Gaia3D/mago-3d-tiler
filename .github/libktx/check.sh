#!/usr/bin/env bash
# Checks a libktx build with LibktxCheck.java against the LWJGL build of the same platform.
# usage: check.sh <LWJGL natives classifier> <library>
set -euo pipefail
CLASSIFIER="$1"
LIBRARY="$2"
LWJGL_VERSION="${LWJGL_VERSION:-3.3.6}"
MAVEN=https://repo1.maven.org/maven2/org/lwjgl
DIR="$(dirname "$0")"

WORK="$(mktemp -d)"
for artifact in "lwjgl/$LWJGL_VERSION/lwjgl-$LWJGL_VERSION.jar" "lwjgl/$LWJGL_VERSION/lwjgl-$LWJGL_VERSION-natives-$CLASSIFIER.jar" \
                "lwjgl-ktx/$LWJGL_VERSION/lwjgl-ktx-$LWJGL_VERSION.jar" "lwjgl-ktx/$LWJGL_VERSION/lwjgl-ktx-$LWJGL_VERSION-natives-$CLASSIFIER.jar"; do
  curl -fsSL -o "$WORK/$(basename "$artifact")" "$MAVEN/$artifact"
done
SEP=":"
if [ "${RUNNER_OS:-}" = "Windows" ]; then
  SEP=";"
  WORK="$(cd "$WORK" && pwd -W)"
fi
CP="$WORK/lwjgl-$LWJGL_VERSION.jar${SEP}$WORK/lwjgl-$LWJGL_VERSION-natives-$CLASSIFIER.jar${SEP}$WORK/lwjgl-ktx-$LWJGL_VERSION.jar"

# the search finds the decoder in the LWJGL build, so not finding it in ours means it is gone
mkdir "$WORK/reference"
(cd "$WORK/reference" && jar xf "../lwjgl-ktx-$LWJGL_VERSION-natives-$CLASSIFIER.jar")
java -cp "$CP" "$DIR/LibktxCheck.java" "$(find "$WORK/reference" -name '*ktx.*' ! -name '*.sha1' | head -1)" --reference
java -cp "$CP" "$DIR/LibktxCheck.java" "$LIBRARY"
