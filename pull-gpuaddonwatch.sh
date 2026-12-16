#!/bin/bash
# watchOS's GPU plug-in (the Metal add-on laid beside the kernel when the watch draws on the phone's GPU, HostedAddonWatch) into a debug
# build's assets (app/src/debug/assets/hosted), beside the files pull-hosted-kit.sh and pull-gpuaddon.sh put there:
#   bash pull-gpuaddonwatch.sh [path of kernel.kc.gpuaddon]
# The default is the add-on of the PC set (D:\watchos-hosted\image\24S118-phone\addon, db209ba2; the file is C:\Users\alper\t1216\twoplane\watch-bicubic-NativeAdrenoMetal.gpuaddon). Its SHA-256 must be the one
# app/src/main/assets/hosted/runtime.json records (gpu_addon_watch) and setup/hosted-watch.json pins (gpuAddon). The file is gitignored and
# goes into debug builds only: a release does not carry it, it downloads it from the url setup/hosted-watch.json pins.
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
SRC=${1:-/d/watchos-hosted/image/24S118-phone/addon/kernel.kc.gpuaddon}
OUT=$HERE/app/src/debug/assets/hosted
JSON=$HERE/app/src/main/assets/hosted/runtime.json
want=$(python -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["gpu_addon_watch"]["sha256"])' "$JSON")
got=$(sha256sum "$SRC" | cut -d' ' -f1)
if [ "$want" != "$got" ]; then
    echo "pull-gpuaddonwatch: $SRC is $got, runtime.json (gpu_addon_watch) records $want" >&2
    exit 1
fi
mkdir -p "$OUT"
cp "$SRC" "$OUT/kernel.kc.gpuaddon.watch"
ls -l "$OUT/kernel.kc.gpuaddon.watch"
echo "$want  kernel.kc.gpuaddon.watch"
