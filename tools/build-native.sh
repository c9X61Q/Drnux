#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
ndk=${ANDROID_NDK_HOME:-"$ANDROID_HOME/ndk/28.2.13676358"}
cc="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang"
dest=app/src/main/jniLibs/arm64-v8a
flags=(-Wall -O2 -Wl,-z,max-page-size=16384)
"$cc" "${flags[@]}" -shared -fPIC tools/pty/termux.c -o "$dest/libtermux.so"
"$cc" "${flags[@]}" -fPIE -pie tools/chroot.c -o "$dest/libenter.so"
