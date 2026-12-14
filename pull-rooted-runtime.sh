#!/bin/bash
# The rooted (takeover) mode's helpers into the debug build: the display helper (its launcher, library and dex), the
# camera helper and the network script, built from the same OneiOS tree and commit as the engine
# (D:\asoft-android\tmp-979\helpers-rgba\build-helpers-rgba.sh; asoft-rgba a07d7507, the engine's: the display helper asks for
# R,G,B,A buffers, #979, and connects again after a guest restart in place). The launcher, the camera helper and the network
# script are the same as from 4ef4cd7: their sources did not change.
# The display helper's library and dex are the merged engine tree's (eda956b7: R,G,B,A buffers and macOS's turn and second
# display together); they come from the engine build's folder.
#   bash pull-rooted-runtime.sh [folder of the helpers' out] [folder of the engine build]
# The engine and the audio helper come with pull-xnuhost.sh. Like them these files are gitignored and go into app/src/oneios,
# which every build carries (app/build.gradle). The app lays them out for root as a runtime (RootedRuntime).
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
SRC=${1:-/d/asoft-android/tmp-979/helpers-rgba/out}
ENG=${2:-/c/asoft-runs/MON2/engine-020/3-ram-sigsafe-eda956b7}
check() {
    local file=$1 want=$2 got
    got=$(sha256sum "$file" | cut -d' ' -f1)
    if [ "$want" != "$got" ]; then
        echo "pull-rooted-runtime: $file is $got, expected $want" >&2
        exit 1
    fi
}
check "$ENG/liboneiosdisplay.so" e2331fc3b8dbe142cd84313b860f59782c758ebe024719a1356532e3b9d93c4f
check "$ENG/liboneios-display.so" b151a8e68767794941f54977fb820a855e9e689deb052051f31c660e2e2b63d9
check "$SRC/jniLibs/arm64-v8a/liboneioscamera.so" 8eab7c14096c757204da9cb0471360c8097370485ee257eb8072816160ebcbe3
check "$ENG/oneios-display.dex" 42375eaa6af9ca5e4b6f748e31296359c05d71d8ae9278a65a5e65302bded0a5
check "$SRC/assets/rooted-runtime/oneios-net.sh" 9f04f164b5d701d831260d8e6f948c50fd3259163354e69ca6fd2c4cd3279d19
mkdir -p "$HERE/app/src/oneios/jniLibs/arm64-v8a" "$HERE/app/src/oneios/assets/rooted-runtime"
cp "$ENG/liboneiosdisplay.so" "$ENG/liboneios-display.so" \
    "$SRC/jniLibs/arm64-v8a/liboneioscamera.so" "$HERE/app/src/oneios/jniLibs/arm64-v8a/"
cp "$ENG/oneios-display.dex" "$SRC/assets/rooted-runtime/oneios-net.sh" \
    "$HERE/app/src/oneios/assets/rooted-runtime/"
ls -l "$HERE/app/src/oneios/jniLibs/arm64-v8a" "$HERE/app/src/oneios/assets/rooted-runtime"
