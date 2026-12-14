#!/bin/bash
# Makes the iOS 16.7.16 (20H392, iPhone10,3) set the phone gets (put-ios16-set.sh), from the PC's set and the k5 kernel:
#   make-ios16-set.sh [--verify-images]
# Run in Git Bash (or WSL with the /mnt paths in SRC, OUT and KERNEL).
#   in : SRC=/c/ios16-hosted/image/20H392 (os.img, systemos.img, app.img + .hashes, data.seed, trust/, overlay/, manifest.json)
#        KERNEL=<the kernel.kc> (+ .hashes), IDENT=<identity.adt>, ADDON=<NativeAdrenoMetal.gpuaddon> (+ .cdhashes): default the files already
#        in OUT (kernel.kc, identity.adt, addon/kernel.kc.gpuaddon); a file given by its path is copied there
#        KERNEL_SHA=<sha256 prefixes the kernel may have, | separated>: default the k5 kernel fe396cf7 and the Metal kernel (see below)
#   out: OUT=/d/watchos-hosted/image/20H392-phone
#        manifest.json        2D: no Metal add-on (what the 2D baseline uses)
#        manifest.addon.json  with kernel.kc.gpuaddon + kernel.kc.gpuaddon.cdhashes (put-ios16-set.sh addon-in)
#        addon/               the add-on's two files, as addon-in puts them next to kernel.kc
# The three images are hard-linked from SRC when OUT is on the same volume; on another volume (the PC set is on C:, the phone's on D:)
# they are copied once and kept (a copy that has the right size is not made again; --verify-images hashes all of them).
set -euo pipefail
SRC=${SRC:-/c/ios16-hosted/image/20H392}
OUT=${OUT:-/d/watchos-hosted/image/20H392-phone}
KERNEL=${KERNEL:-$OUT/kernel.kc}
IDENT=${IDENT:-$OUT/identity.adt}
ADDON=${ADDON:-$OUT/addon/kernel.kc.gpuaddon}
KERNEL_SHA=${KERNEL_SHA:-fe396cf7|8a676434|3daabd59}
HERE=$(cd "$(dirname "$0")" && pwd)
die() { echo "make-ios16-set: $*" >&2; exit 1; }
for f in "$SRC/manifest.json" "$SRC/os.img" "$SRC/systemos.img" "$SRC/app.img" "$SRC/os.img.hashes" "$SRC/systemos.img.hashes" \
         "$SRC/app.img.hashes" "$SRC/data.seed" "$SRC/trust/static.trustcache" "$SRC/overlay/userland/xnuhost.conf" \
         "$SRC/overlay/userland/ios16-first-boot.json" "$HERE/xnuhost.conf" "$KERNEL" "$KERNEL.hashes" "$IDENT" "$ADDON" "$ADDON.cdhashes"; do
  [ -f "$f" ] || die "missing $f"
done
ksha=$(sha256sum "$KERNEL" | cut -d' ' -f1)
okk=0; for pre in ${KERNEL_SHA//|/ }; do case "$ksha" in "$pre"*) okk=1;; esac; done
[ $okk = 1 ] || die "$KERNEL ($ksha) is none of the kernels $KERNEL_SHA"
mkdir -p "$OUT/trust" "$OUT/overlay/userland" "$OUT/addon"
for img in os.img systemos.img app.img; do
  if [ "$OUT/$img" -ef "$SRC/$img" ]; then continue; fi
  if [ -f "$OUT/$img" ] && [ "$(stat -c %s "$OUT/$img")" = "$(stat -c %s "$SRC/$img")" ]; then continue; fi
  rm -f "$OUT/$img"
  if ln "$SRC/$img" "$OUT/$img" 2>/dev/null; then echo "hard link $img"; else echo "copy $img (not one volume)"; cp "$SRC/$img" "$OUT/$img"; fi
done
cp -f "$SRC/os.img.hashes" "$SRC/systemos.img.hashes" "$SRC/app.img.hashes" "$SRC/data.seed" "$OUT/"
cp -f "$SRC"/trust/* "$OUT/trust/"
cp -f "$SRC"/overlay/userland/* "$OUT/overlay/userland/"
[ "$KERNEL" -ef "$OUT/kernel.kc" ] || { cp -f "$KERNEL" "$OUT/kernel.kc"; cp -f "$KERNEL.hashes" "$OUT/kernel.kc.hashes"; }
[ "$IDENT" -ef "$OUT/identity.adt" ] || cp -f "$IDENT" "$OUT/identity.adt"
[ "$ADDON" -ef "$OUT/addon/kernel.kc.gpuaddon" ] || { cp -f "$ADDON" "$OUT/addon/kernel.kc.gpuaddon"; cp -f "$ADDON.cdhashes" "$OUT/addon/kernel.kc.gpuaddon.cdhashes"; }
cp -f "$HERE/xnuhost.conf" "$OUT/xnuhost.conf"
python -I "$HERE/make-ios16-manifest.py" "$(cygpath -m "$SRC/manifest.json" 2>/dev/null || echo "$SRC/manifest.json")" "$(cygpath -m "$OUT" 2>/dev/null || echo "$OUT")" ${1:+"$1"}
echo "make-ios16-set: $OUT"
df -h "$OUT" | tail -1
