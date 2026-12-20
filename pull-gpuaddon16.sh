#!/bin/bash
# iOS 16's GPU plug-in (the Metal add-on laid beside the kernel when the user chooses Graphics: Phone GPU, HostedAddon16) into a debug
# build's assets (app/src/debug/assets/hosted), beside the files pull-hosted-kit.sh and pull-gpuaddon.sh put there:
#   bash pull-gpuaddon16.sh [path of kernel.kc.gpuaddon]
# The default is the alpha-fetch add-on (e4ef3ee9: Control Centre draws, the brightness slider does not end backboardd; C:\asoft-runs\i16fix2). Its SHA-256 must be the one
# app/src/main/assets/hosted/runtime.json records (gpu_addon_ios16) and setup/hosted16.json pins (gpuAddon). The file is gitignored and goes
# into debug builds only: a release does not carry it, it downloads it from the url setup/hosted16.json pins.
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
SRC=${1:-/c/asoft-runs/i16fix2/ios16-alphafetch-NativeAdrenoMetal.gpuaddon}
OUT=$HERE/app/src/debug/assets/hosted
JSON=$HERE/app/src/main/assets/hosted/runtime.json
want=$(python -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["gpu_addon_ios16"]["sha256"])' "$JSON")
got=$(sha256sum "$SRC" | cut -d' ' -f1)
if [ "$want" != "$got" ]; then
    echo "pull-gpuaddon16: $SRC is $got, runtime.json (gpu_addon_ios16) records $want" >&2
    exit 1
fi
mkdir -p "$OUT"
cp "$SRC" "$OUT/kernel.kc.gpuaddon.ios16"
ls -l "$OUT/kernel.kc.gpuaddon.ios16"
echo "$want  kernel.kc.gpuaddon.ios16"
