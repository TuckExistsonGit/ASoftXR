#!/bin/bash
# Makes the iOS 16.7.16 (20H392, iPhone10,3) set the phone gets (put-ios16-set.sh), from the PC's set and the k5 kernel:
#   make-ios16-set.sh [--verify-images]
# Run in Git Bash (or WSL with the /mnt paths in SRC, OUT and KERNEL).
#   in : SRC=/c/ios16-hosted/image/20H392 (os.img, systemos.img, app.img + .hashes, data.seed, trust/, overlay/, manifest.json)
#        KERNEL=<k5 kernel.kc> (+ .hashes), IDENT=<identity.adt>; fetched from WSL (/root/asoft-ios16/k5, /root/asoft-ios16) when
#        not given as files
#   out: OUT=/d/watchos-hosted/image/20H392-phone
# The three images are hard-linked from SRC when OUT is on the same volume; on another volume (the PC set is on C:, the phone's on D:)
# they are copied once and kept (a copy that has the right size is not made again; --verify-images hashes all of them).
set -euo pipefail
SRC=${SRC:-/c/ios16-hosted/image/20H392}
OUT=${OUT:-/d/watchos-hosted/image/20H392-phone}
KERNEL=${KERNEL:-$OUT/kernel.kc}
IDENT=${IDENT:-$OUT/identity.adt}
HERE=$(cd "$(dirname "$0")" && pwd)
die() { echo "make-ios16-set: $*" >&2; exit 1; }
for f in "$SRC/manifest.json" "$SRC/os.img" "$SRC/systemos.img" "$SRC/app.img" "$SRC/os.img.hashes" "$SRC/systemos.img.hashes" \
         "$SRC/app.img.hashes" "$SRC/data.seed" "$SRC/trust/static.trustcache" "$SRC/overlay/userland/xnuhost.conf" \
         "$SRC/overlay/userland/ios16-first-boot.json" "$HERE/xnuhost.conf" "$KERNEL" "$KERNEL.hashes" "$IDENT"; do
  [ -f "$f" ] || die "missing $f"
done
case "$(sha256sum "$KERNEL" | cut -d' ' -f1)" in fe396cf7*) ;; *) die "$KERNEL is not the k5 kernel fe396cf7...";; esac
mkdir -p "$OUT/trust" "$OUT/overlay/userland"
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
cp -f "$HERE/xnuhost.conf" "$OUT/xnuhost.conf"
python -I "$HERE/make-ios16-manifest.py" "$(cygpath -m "$SRC/manifest.json" 2>/dev/null || echo "$SRC/manifest.json")" "$(cygpath -m "$OUT" 2>/dev/null || echo "$OUT")" ${1:+"$1"}
echo "make-ios16-set: $OUT"
df -h "$OUT" | tail -1
