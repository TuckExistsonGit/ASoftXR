#!/bin/bash
# Drawing through the phone's own Vulkan driver (G1, HostedGate: a phone without Adreno): the GPU process and the Metal-to-Vulkan layer
# it loads, into app/src/oneios/jniLibs beside the engine, which every build carries:
#   bash pull-g1.sh [path of libasoftgpuhost.so] [path of libreims_vgpu.so]
# The default is the pair runtime.json describes (gpu_host: asoft-gpu-host 51c84e3; vulkan_layer: reims-vgpu asoft/g1-warm 51ab829).
# The SHA-256 of each must be the one app/src/main/assets/hosted/runtime.json records. The files are gitignored: no commit carries them,
# every APK that has them does (about 22 MB). A build without them, or whose runtime.json names no kernel for the guest's driver
# (gpu_addon.vulkan_kernel), draws a phone without Adreno on the CPU (HostedRun.vulkanCarried).
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
HOST=${1:-/c/asoft-runs/g1-020/libasoftgpuhost.so}
LAYER=${2:-/c/asoft-runs/g1-020/libreims_vgpu.so}
OUT=$HERE/app/src/oneios/jniLibs/arm64-v8a
JSON=$HERE/app/src/main/assets/hosted/runtime.json
want() { python -I -c 'import json,sys; print(json.load(open(sys.argv[1]))[sys.argv[2]]["sha256"])' "$JSON" "$1"; }
check() {
    local file=$1 key=$2 got
    got=$(sha256sum "$file" | cut -d' ' -f1)
    if [ "$(want "$key")" != "$got" ]; then
        echo "pull-g1: $file is $got, runtime.json ($key) records $(want "$key")" >&2
        exit 1
    fi
}
check "$HOST" gpu_host
check "$LAYER" vulkan_layer
mkdir -p "$OUT"
cp "$HOST" "$OUT/libasoftgpuhost.so"
cp "$LAYER" "$OUT/libreims_vgpu.so"
ls -l "$OUT/libasoftgpuhost.so" "$OUT/libreims_vgpu.so"
echo "$(want gpu_host)  libasoftgpuhost.so"
echo "$(want vulkan_layer)  libreims_vgpu.so"
