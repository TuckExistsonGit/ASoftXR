#!/bin/bash
# The rooted (takeover) mode's helpers into the debug build: the display helper (its launcher, library and dex), the
# camera helper and the network script, built from the same OneiOS tree and commit as the engine
# (D:\asoft-android\tmp-rooted-k0\helpers\build-rooted-helpers.sh; k2-overlay bfdc036c: runtime/display,
# runtime/bridges/camera and runtime/bridges/net are unchanged up to 4ef4cd7, the tree they were built from).
# macOS's branch: the display helper's library and dex come from the bt-land engine clone (083f1d7: the turn for rotate=
# and, in a takeover, a mirror on a DisplayPort monitor), staged with the unchanged launcher, camera helper and network
# script in D:soft-android	mp-macos-apptland-083f1d7.
#   bash pull-rooted-runtime.sh [folder of the build's out]
# The engine and the audio helper come with pull-xnuhost.sh. Like them these files are gitignored and go into app/src/oneios,
# which every build carries (app/build.gradle). The app lays them out for root as a runtime (RootedRuntime).
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
SRC=${1:-/d/asoft-android/tmp-macos-app/btland-083f1d7}
check() {
    local file=$1 want=$2 got
    got=$(sha256sum "$file" | cut -d' ' -f1)
    if [ "$want" != "$got" ]; then
        echo "pull-rooted-runtime: $file is $got, expected $want" >&2
        exit 1
    fi
}
check "$SRC/jniLibs/arm64-v8a/liboneiosdisplay.so" e2331fc3b8dbe142cd84313b860f59782c758ebe024719a1356532e3b9d93c4f
check "$SRC/jniLibs/arm64-v8a/liboneios-display.so" 072d0d784288a34d317fee57e82f478996800eedc7f06b2e03490d6e9b7ec4e3
check "$SRC/jniLibs/arm64-v8a/liboneioscamera.so" 8eab7c14096c757204da9cb0471360c8097370485ee257eb8072816160ebcbe3
check "$SRC/assets/rooted-runtime/oneios-display.dex" f0e7c3225cff1df9513b96ce451982d6faebbaae259a6ec14475c4537050f175
check "$SRC/assets/rooted-runtime/oneios-net.sh" 9f04f164b5d701d831260d8e6f948c50fd3259163354e69ca6fd2c4cd3279d19
mkdir -p "$HERE/app/src/oneios/jniLibs/arm64-v8a" "$HERE/app/src/oneios/assets/rooted-runtime"
cp "$SRC/jniLibs/arm64-v8a/liboneiosdisplay.so" "$SRC/jniLibs/arm64-v8a/liboneios-display.so" \
    "$SRC/jniLibs/arm64-v8a/liboneioscamera.so" "$HERE/app/src/oneios/jniLibs/arm64-v8a/"
cp "$SRC/assets/rooted-runtime/oneios-display.dex" "$SRC/assets/rooted-runtime/oneios-net.sh" \
    "$HERE/app/src/oneios/assets/rooted-runtime/"
ls -l "$HERE/app/src/oneios/jniLibs/arm64-v8a" "$HERE/app/src/oneios/assets/rooted-runtime"
