#!/bin/bash
# Makes the watchOS 27.2 (24S118, Watch7,1) set the phone gets (put-watch-set.sh), from the PC's set and the newer kernel:
#   make-watch-set.sh [--verify-os]
# Run in WSL (distro ios-emu). Never copies os.img: it is a hard link to the PC set's file (same C: volume).
#   in : SRC=/mnt/c/watchos-hosted/image/24S118 (os.img, os.img.hashes, data.seed, trust/, overlay/)
#        KERNEL=/root/asoft-watch/k5d/kernel.kc (+ .hashes), IDENT=/root/asoft-watch/identity.adt,
#        ADDON=/root/asoft-watch/metal/out-next/NativeAdrenoMetal.gpuaddon (+ .cdhashes)
#   out: OUT=/mnt/c/watchos-hosted/image/24S118-phone
#        manifest.json        2D: no Metal add-on (what the first phone run uses)
#        manifest.addon.json  with kernel.kc.gpuaddon + kernel.kc.gpuaddon.cdhashes (put-watch-set.sh addon-in)
#        addon/               the add-on's two files, as put-watch-set.sh addon-in puts them next to kernel.kc
# --verify-os also hashes os.img (9 GB) and refuses a manifest whose os.img SHA-256 is not the file's.
set -euo pipefail
SRC=${SRC:-/mnt/c/watchos-hosted/image/24S118}
OUT=${OUT:-/mnt/c/watchos-hosted/image/24S118-phone}
KERNEL=${KERNEL:-/root/asoft-watch/k5d/kernel.kc}
IDENT=${IDENT:-/root/asoft-watch/identity.adt}
ADDON=${ADDON:-$([ -f /root/asoft-watch/metal/out-next2/NativeAdrenoMetal.gpuaddon ] && echo /root/asoft-watch/metal/out-next2/NativeAdrenoMetal.gpuaddon || echo /root/asoft-watch/metal/out-next/NativeAdrenoMetal.gpuaddon)}
HERE=$(cd "$(dirname "$0")" && pwd)
die() { echo "make-watch-set: $*" >&2; exit 1; }
for f in "$SRC/manifest.json" "$SRC/os.img" "$SRC/os.img.hashes" "$SRC/data.seed" "$SRC/trust/static.trustcache" \
         "$SRC/overlay/userland/xnuhost.conf" "$SRC/overlay/userland/watchos-first-boot.json" "$KERNEL" "$KERNEL.hashes" "$IDENT" \
         "$ADDON" "$ADDON.cdhashes" "$HERE/xnuhost.conf"; do
  [ -f "$f" ] || die "missing $f"
done
[ "$(sha256sum "$KERNEL" | cut -d' ' -f1)" = 792a0c9da1059f347b8eb94e10467225d3a327dd738804686e3edfc759e23534 ] || die "$KERNEL is not the k5d kernel 792a0c9d..."
mkdir -p "$OUT/trust" "$OUT/overlay/userland" "$OUT/addon"
[ "$OUT/os.img" -ef "$SRC/os.img" ] || { rm -f "$OUT/os.img"; ln "$SRC/os.img" "$OUT/os.img" || die "cannot hard-link os.img (not one volume?)"; }
cp -f "$SRC/os.img.hashes" "$SRC/data.seed" "$OUT/"
cp -f "$SRC/trust/static.trustcache" "$OUT/trust/"
cp -f "$SRC/overlay/userland/xnuhost.conf" "$SRC/overlay/userland/watchos-first-boot.json" "$OUT/overlay/userland/"
cp -f "$KERNEL" "$OUT/kernel.kc"
cp -f "$KERNEL.hashes" "$OUT/kernel.kc.hashes"
cp -f "$IDENT" "$OUT/identity.adt"
cp -f "$HERE/xnuhost.conf" "$OUT/xnuhost.conf"
cp -f "$ADDON" "$OUT/addon/kernel.kc.gpuaddon"
cp -f "$ADDON.cdhashes" "$OUT/addon/kernel.kc.gpuaddon.cdhashes"
python3 -I "$HERE/make-watch-manifest.py" "$SRC/manifest.json" "$OUT" ${1:+"$1"}
echo "make-watch-set: $OUT"
df -h /mnt/c | tail -1
