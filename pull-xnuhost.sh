#!/bin/bash
# iOS 27's engine (xnuhost, with and without root) and its audio helper into app/src/oneios/jniLibs, which every build carries:
#   bash pull-xnuhost.sh [path of libxnuhost.so] [path of liboneiosaudio.so]
# The default is the build runtime.json describes (the one engine of iOS 27 and macOS, eda956b7); the audio helper's bytes did not
# change with it, so its default is the file of the macOS bring-up's build.
# The SHA-256 of each must be the one app/src/main/assets/hosted/runtime.json records (engine, audio_helper). The files are gitignored: no commit carries them, every APK does (app/build.gradle).
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
SRC=${1:-/c/asoft-runs/MON2/engine-020/3-ram-sigsafe-eda956b7/libxnuhost.so}
HELPER=${2:-/d/asoft-android/tmp-macos-setup/engine-tp-4c6fdbc/jniLibs/arm64-v8a/liboneiosaudio.so}
OUT=$HERE/app/src/oneios/jniLibs/arm64-v8a
JSON=$HERE/app/src/main/assets/hosted/runtime.json
want() { python -I -c 'import json,sys; print(json.load(open(sys.argv[1]))[sys.argv[2]]["sha256"])' "$JSON" "$1"; }
check() {
    local file=$1 key=$2 got
    got=$(sha256sum "$file" | cut -d' ' -f1)
    if [ "$(want "$key")" != "$got" ]; then
        echo "pull-xnuhost: $file is $got, runtime.json ($key) records $(want "$key")" >&2
        exit 1
    fi
}
check "$SRC" engine
check "$HELPER" audio_helper
mkdir -p "$OUT"
cp "$SRC" "$OUT/libxnuhost.so"
cp "$HELPER" "$OUT/liboneiosaudio.so"
ls -l "$OUT/libxnuhost.so" "$OUT/liboneiosaudio.so"
echo "$(want engine)  libxnuhost.so"
echo "$(want audio_helper)  liboneiosaudio.so"
