#!/usr/bin/env bash
# 编译寄生宿主 so 并放进 APK assets
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NDK="${ANDROID_NDK_HOME:-/opt/android-sdk/ndk/29.0.14206865}"
OUT="$ROOT/manager/app/src/main/assets/libssu_host.so"

cmake -S "$ROOT/injector/host" -B "$ROOT/injector/host/build" \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 \
  -DCMAKE_BUILD_TYPE=Release >/dev/null
cmake --build "$ROOT/injector/host/build" -j"$(nproc)" >/dev/null

mkdir -p "$(dirname "$OUT")"
cp "$ROOT/injector/host/build/libssu_host.so" "$OUT"
ls -lh "$OUT"
