#!/usr/bin/env bash
# 编译宿主内面板（Java → dex → hostui.apk）
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JDK="${JAVA_HOME:-/opt/jdk21}"
BT="${ANDROID_BUILD_TOOLS:-/opt/android-sdk/build-tools/37.0.0}"
JAR="$(ls /opt/android-sdk/platforms/*/android.jar | tail -1)"
SRC="$ROOT/injector/hostui"
OUT="$SRC/out"

rm -rf "$OUT" && mkdir -p "$OUT/classes"
"$JDK/bin/javac" -source 8 -target 8 -bootclasspath "$JAR" -classpath "$JAR" \
  -d "$OUT/classes" $(find "$SRC/src" -name '*.java')
PATH="$JDK/bin:$PATH" "$BT/d8" --min-api 26 --output "$OUT" $(find "$OUT/classes" -name '*.class')
( cd "$OUT" && zip -q hostui.apk classes.dex )
cp "$OUT/hostui.apk" "$ROOT/manager/app/src/main/assets/hostui.apk"
ls -lh "$ROOT/manager/app/src/main/assets/hostui.apk"
