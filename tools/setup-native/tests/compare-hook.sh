#!/bin/bash
# Runs the Python image-hook and the Rust port (asoft-setup hook-dir) over the same synthetic root and Data copy, and compares every file.
#   bash compare-hook.sh KIT_DIR ASOFT_SETUP WORK_DIR [ROOTTWEAK_ARGS]
# KIT_DIR: the unpacked iOS 27 helper kit (oneios/userland/..., bin/helpers, bin/NativeAdrenoMetal.bundle). Small: a few MB are written.
set -eu
KIT=$1; T=$2; W=$3; ARGS=${4:-}
HERE=$(cd "$(dirname "$0")" && pwd)
rm -rf "$W"; mkdir -p "$W"
python3 -I "$HERE/make-synthetic.py" "$W/in" "$KIT/oneios/userland/config" > /dev/null
for side in py rs; do
  mkdir -p "$W/$side"; cp -a "$W/in/data" "$W/$side/data"; mkdir "$W/$side/overlay"; : > "$W/$side/owners.tsv"; : > "$W/$side/info.json"
done
env -i ONEIOS_HOOK_API=1 ONEIOS_BUILD=24A446 ONEIOS_OS_ROOT="$W/in/root" ONEIOS_DATA="$W/py/data" ONEIOS_OVERLAY="$W/py/overlay" \
  ONEIOS_OWNERS="$W/py/owners.tsv" ONEIOS_INFO="$W/py/info.json" ONEIOS_HELPERS="$KIT/bin/helpers" ONEIOS_METAL_PLUGIN="$KIT/bin/NativeAdrenoMetal.bundle" \
  ONEIOS_CAMERA_PLUGIN="$KIT/no-camera-plugin" ONEIOS_SCALE=3 ONEIOS_ROOTTWEAK_ARGS="$ARGS" \
  python3 -I -B -X utf8 "$KIT/oneios/userland/image-hook" > "$W/py/stdout.txt"
"$T" hook-dir --root "$W/in/root" --data "$W/rs/data" --overlay "$W/rs/overlay" --owners "$W/rs/owners.tsv" --info "$W/rs/info.json" --build 24A446 \
  --helpers "$KIT/bin/helpers" --metal-plugin "$KIT/bin/NativeAdrenoMetal.bundle" --scale 3 --roottweak-args "$ARGS" --config "$KIT/oneios/userland/config" > "$W/rs/stdout.txt"
if diff -r "$W/py" "$W/rs" > "$W/diff.txt" 2>&1; then echo "SAME: every file of the Python hook's data, overlay, owners, info and stdout equals the port's"; else echo "DIFFERENT:"; head -40 "$W/diff.txt"; exit 1; fi
