#!/bin/bash
# dav1d (BSD-2-Clause), 8-bit only, as static libraries for the boot video decoder (app/src/main/cpp/bootvideo):
#   bash tools/build-dav1d.sh          arm64-v8a, API 29, into app/src/main/cpp/bootvideo/dav1d/arm64-v8a (git-ignored; CMake links it when present)
#   bash tools/build-dav1d.sh host     x86_64 Linux, C only (no nasm needed; ASM=1 for the asm build), into WORK/host/install
#   bash tools/build-dav1d.sh test     both the above, then app/src/main/cpp/bootvideo/bootvideo_test.c as plain executables:
#                                      WORK/test/bootvideo_test-host (x86_64) and bootvideo_test-arm64 (also copied to bootvideo/dav1d/)
# VER: dav1d tag (default 1.5.1); NDK: default /root/android-build/ndk (r29); WORK: default /root/wt/boot-video-dav1d.
# Takes /root/asoft-build.lock like the other builds on the shared WSL. Needs git, meson and ninja.
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
VER=${VER:-1.5.1}
NDK=${NDK:-/root/android-build/ndk}
WORK=${WORK:-/root/wt/boot-video-dav1d}
API=${API:-29}
if [ -z "${ASOFT_BUILD_LOCKED:-}" ]; then
    ASOFT_BUILD_LOCKED=1 exec flock /root/asoft-build.lock bash "$0" "$@"
fi
mkdir -p "$WORK"
[ -f "$WORK/dav1d/meson.build" ] || git clone --depth 1 --branch "$VER" https://code.videolan.org/videolan/dav1d.git "$WORK/dav1d"
FLAGS="-Dbitdepths=8 -Denable_tools=false -Denable_tests=false -Denable_examples=false -Ddefault_library=static -Dbuildtype=release -Dstrip=true"
host_build() {
    rm -rf "$WORK/host"
    meson setup "$WORK/host" "$WORK/dav1d" $FLAGS -Denable_asm=$([ "${ASM:-0}" = 1 ] && echo true || echo false) --prefix="$WORK/host/install" --libdir=lib
    ninja -C "$WORK/host" install
}
if [ "${1:-}" = host ]; then host_build; exit 0; fi
BIN=$(echo "$NDK"/toolchains/llvm/prebuilt/*/bin)
[ -x "$BIN/aarch64-linux-android$API-clang" ] || { echo "build-dav1d: no aarch64-linux-android$API-clang in $BIN" >&2; exit 1; }
cat > "$WORK/android-arm64.txt" <<CROSS
[binaries]
c = '$BIN/aarch64-linux-android$API-clang'
ar = '$BIN/llvm-ar'
strip = '$BIN/llvm-strip'
[host_machine]
system = 'android'
cpu_family = 'aarch64'
cpu = 'armv8-a'
endian = 'little'
CROSS
rm -rf "$WORK/arm64"
meson setup "$WORK/arm64" "$WORK/dav1d" --cross-file "$WORK/android-arm64.txt" $FLAGS --prefix="$WORK/arm64/install" --libdir=lib
ninja -C "$WORK/arm64" install
OUT=$HERE/app/src/main/cpp/bootvideo/dav1d/arm64-v8a
rm -rf "$OUT"; mkdir -p "$OUT"
cp -r "$WORK/arm64/install/include" "$WORK/arm64/install/lib/libdav1d.a" "$OUT/"
ls -l "$OUT/libdav1d.a"
if [ "${1:-}" = test ]; then
    host_build
    mkdir -p "$WORK/test"
    SRC=$HERE/app/src/main/cpp/bootvideo
    gcc -O2 -Wall -I"$SRC" -I"$WORK/host/install/include" "$SRC/bootvideo_test.c" "$SRC/bootvideo_core.c" "$WORK/host/install/lib/libdav1d.a" -lpthread -o "$WORK/test/bootvideo_test-host"
    "$BIN/aarch64-linux-android$API-clang" -O2 -Wall -I"$SRC" -I"$OUT/include" "$SRC/bootvideo_test.c" "$SRC/bootvideo_core.c" "$OUT/libdav1d.a" -o "$WORK/test/bootvideo_test-arm64"
    "$BIN/llvm-strip" "$WORK/test/bootvideo_test-arm64"
    cp "$WORK/test/bootvideo_test-arm64" "$OUT/../"
    ls -l "$WORK/test"
fi
