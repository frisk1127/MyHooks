#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
output=app/src/main/jniLibs/arm64-v8a/libnncompat.so
mkdir -p "$(dirname "$output")"
if [ "$(uname -o 2>/dev/null || true)" = Android ]; then
    compiler=clang
    stripper=llvm-strip
else
    ndk="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
    : "${ndk:?Set ANDROID_NDK_HOME to build the arm64 compatibility library}"
    case "$(uname -s)" in
        Darwin) host_tag=darwin-x86_64 ;;
        *) host_tag=linux-x86_64 ;;
    esac
    toolchain="$ndk/toolchains/llvm/prebuilt/$host_tag/bin"
    compiler="$toolchain/aarch64-linux-android26-clang"
    stripper="$toolchain/llvm-strip"
fi
"$compiler" -shared -fPIC -O2 -Wall -Wextra -Werror -fvisibility=hidden \
    -mbranch-protection=standard -Wl,-z,max-page-size=16384 \
    app/src/main/cpp/nn_compat.c -o "$output" -llog -ldl
"$stripper" --strip-unneeded "$output"
chmod 644 "$output"
