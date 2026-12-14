#!/bin/bash
# Python hooks (image-hook-ios16, image-hook-watchos, make-identity.py) against the Rust port over synthetic volumes.
#   bash compare-guests.sh GUESTS_DIR ASOFT_SETUP WORK_DIR      GUESTS_DIR holds image-hook-ios16, image-hook-watchos, make-identity.py
set -eu
G=$1; T=$2; W=$3
HERE=$(cd "$(dirname "$0")" && pwd)
rm -rf "$W"; mkdir -p "$W"
python3 -I "$HERE/make-synthetic-guests.py" "$W/in"
rc=0
for kind in ios16 watchos; do
  dir=$([ $kind = ios16 ] && echo ios16 || echo watch)
  for side in py rs; do
    mkdir -p "$W/$kind-$side"; cp -a "$W/in/$dir/data" "$W/$kind-$side/data"; mkdir "$W/$kind-$side/overlay"; : > "$W/$kind-$side/owners.tsv"; : > "$W/$kind-$side/info.json"
  done
  sysenv=
  [ $kind = ios16 ] && sysenv="ONEIOS_SYSTEMOS_ROOT=$W/in/ios16/sys"
  build=$([ $kind = ios16 ] && echo 20H392 || echo 24S118)
  env -i ONEIOS_HOOK_API=1 ONEIOS_BUILD=$build ONEIOS_OS_ROOT="$W/in/$dir/root" $sysenv ONEIOS_DATA="$W/$kind-py/data" ONEIOS_OVERLAY="$W/$kind-py/overlay" \
    ONEIOS_OWNERS="$W/$kind-py/owners.tsv" ONEIOS_INFO="$W/$kind-py/info.json" ONEIOS_SCALE=${SCALE:-} ONEIOS_AUTOLOCK="${AUTOLOCK:-}" \
    python3 -I -B -X utf8 "$G/image-hook-$kind" > "$W/$kind-py/stdout.txt"
  sysarg=
  [ $kind = ios16 ] && sysarg="--sysroot $W/in/ios16/sys"
  "$T" guest-dir --kind $kind --root "$W/in/$dir/root" $sysarg --data "$W/$kind-rs/data" --overlay "$W/$kind-rs/overlay" --owners "$W/$kind-rs/owners.tsv" \
    --info "$W/$kind-rs/info.json" --build $build ${SCALE:+--scale $SCALE} ${AUTOLOCK:+--autolock $AUTOLOCK} > "$W/$kind-rs/stdout.txt"
  if diff -r "$W/$kind-py" "$W/$kind-rs" > "$W/diff-$kind.txt" 2>&1; then echo "SAME: $kind hook"; else echo "DIFFERENT: $kind"; head -30 "$W/diff-$kind.txt"; rc=1; fi
done
python3 -I "$G/make-identity.py" "$W/in/devicetree.bin" "$W/id-py.adt" > "$W/id-py.txt"
"$T" guest-dir --kind identity --src "$W/in/devicetree.bin" --out "$W/id-rs.adt" > "$W/id-rs.txt"
sed -i "s#$W/id-py.adt#X#" "$W/id-py.txt"; sed -i "s#$W/id-rs.adt#X#" "$W/id-rs.txt"
if cmp "$W/id-py.adt" "$W/id-rs.adt" && diff "$W/id-py.txt" "$W/id-rs.txt"; then echo "SAME: make-identity"; else echo "DIFFERENT: make-identity"; rc=1; fi
exit $rc
