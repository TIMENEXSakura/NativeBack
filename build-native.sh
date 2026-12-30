#!/usr/bin/env bash
set -euo pipefail
if [ -z "${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}" ] && [ -r "$HOME/Android/env.sh" ]; then
    source "$HOME/Android/env.sh"
fi
ndk="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
: "${ndk:?Set ANDROID_NDK_HOME to the Android NDK directory}"
cd "$(dirname "$0")"
bin=""
for candidate in "$ndk"/toolchains/llvm/prebuilt/*/bin; do
    if [ -x "$candidate/aarch64-linux-android34-clang++" ] && [ -x "$candidate/llvm-nm" ]; then
        bin="$candidate"
        break
    fi
done
[ -n "$bin" ] || { echo "Android NDK arm64 compiler not found" >&2; exit 1; }
file=bridge/build/native/arm64-v8a/libnativeback.so
mkdir -p "$(dirname "$file")"
"$bin/aarch64-linux-android34-clang++" -std=c++20 -static-libstdc++ -O2 -shared -fPIC \
    -fvisibility=hidden -fvisibility-inlines-hidden -fno-exceptions -fno-rtti \
    -mbranch-protection=standard -Wall -Wextra -Werror -Wl,--no-undefined \
    -Wl,-z,max-page-size=16384 -Wl,-z,relro,-z,now -Wl,--exclude-libs,ALL \
    -Wl,-soname,libnativeback.so -Wl,-s -o "$file" bridge/src/main/cpp/bridge.cpp \
    bridge/src/main/cpp/icon_observer.S bridge/src/main/cpp/gesture_consumer.S bridge/src/main/cpp/home_choice.S bridge/src/main/cpp/drag_targets.S -llog -lbinder_ndk -landroid -ldl
"$bin/llvm-nm" -D --defined-only "$file" | grep -w native_init
