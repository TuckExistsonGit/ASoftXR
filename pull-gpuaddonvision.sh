#!/bin/bash
# visionOS's GPU plug-in package (the Metal add-on, a required part of its set, with its licence texts: HostedAddonVision) into a
# debug build's assets (app/src/debug/assets/hosted), beside the files pull-hosted-kit.sh put there:
#   bash pull-gpuaddonvision.sh [path of hostedvision-gpu-addon-24N120[-TESTONLY].tar.gz]
# The default is the file setup/hosted-vision.json names, in tmp-vision-setup/kits/lockk68 (made by tools/guests-setup/mk_vision_pair.py).
# Its SHA-256 must be the one the plan's gpuAddon.package pins. It is carried as NAME.asset (the build tools unpack an asset named
# .gz). The file is gitignored and goes into debug builds only: a release does not carry it (GPL and LGPL code), its setup
# downloads it from the url the plan pins.
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
JSON=$HERE/setup/hosted-vision.json
pin() { python -I -c 'import json,sys; print(json.load(open(sys.argv[1], encoding="utf-8"))["gpuAddon"]["package"][sys.argv[2]])' "$JSON" "$1"; }
NAME=$(pin url | sed 's#.*/##')
SRC=${1:-/d/asoft-android/tmp-vision-setup/kits/lockk68/$NAME}
OUT=$HERE/app/src/debug/assets/hosted
want=$(pin sha256)
got=$(sha256sum "$SRC" | cut -d' ' -f1)
if [ "$want" != "$got" ]; then
    echo "pull-gpuaddonvision: $SRC is $got, hosted-vision.json (gpuAddon.package) pins $want" >&2
    exit 1
fi
mkdir -p "$OUT"
rm -f "$OUT/kernel.kc.gpuaddon.vision"
cp "$SRC" "$OUT/$NAME.asset"
ls -l "$OUT/$NAME.asset"
echo "$want  $NAME.asset"
