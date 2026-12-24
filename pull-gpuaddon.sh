#!/bin/bash
# iOS 27's GPU plug-in (the Metal add-on laid beside the kernel, HostedAddon) into a debug build's assets (app/src/debug/assets/hosted),
# beside the two kits pull-hosted-kit.sh puts there:
#   bash pull-gpuaddon.sh [path of kernel.kc.gpuaddon]
# The default is the candidate built on the PC (C:\asoft-runs\three\addon: d153eb15 = C:\asoft-runs\catchup\rel020\addon with the Metal plug-in's
# two files built again for YCbCr surfaces, the app switcher's cards; that one: D:\asoft-android\tmp-ram\addon-020-720's ccd0fb3c with the job list,
# 9062a8d3, plus reims-graphics.bundle for drawing through the phone's own Vulkan driver, 08cefd43, with the Turnip file's wait for any of several
# semaphores and sapd's sign-in retry cap: 3f2046ae; 08cefd43 is in C:\asoft-runs\g1-020\addon). Its SHA-256 must be the one
# app/src/main/assets/hosted/runtime.json records (gpu_addon) and setup/hosted27.json pins (gpuAddon). The file is gitignored and goes
# into debug builds only: a release does not carry it, it downloads it from the url setup/hosted27.json pins (HostedAddon).
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
SRC=${1:-/c/asoft-runs/three/addon/kernel.kc.gpuaddon}
OUT=$HERE/app/src/debug/assets/hosted
JSON=$HERE/app/src/main/assets/hosted/runtime.json
want=$(python -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["gpu_addon"]["sha256"])' "$JSON")
got=$(sha256sum "$SRC" | cut -d' ' -f1)
if [ "$want" != "$got" ]; then
    echo "pull-gpuaddon: $SRC is $got, runtime.json (gpu_addon) records $want" >&2
    exit 1
fi
mkdir -p "$OUT"
cp "$SRC" "$OUT/kernel.kc.gpuaddon"
ls -l "$OUT/kernel.kc.gpuaddon"
echo "$want  kernel.kc.gpuaddon"
