#!/bin/bash
# Puts the watchOS 27.2 set (make-watch-set.sh made it) into the folder of the watch app, com.asoft.ios.watch, through run-as.
#   bash tools/watch/put-watch-set.sh put        every file of manifest.json into files/hostedwatch/image, manifest last
#   bash tools/watch/put-watch-set.sh addon-in   the Metal add-on next to kernel.kc, then manifest.addon.json as manifest.json
#   bash tools/watch/put-watch-set.sh addon-out  manifest.json (2D) back as manifest.json, then the add-on's files removed
#   bash tools/watch/put-watch-set.sh status     what the folder holds, sizes against the manifest (no hashing)
#   bash tools/watch/put-watch-set.sh verify     status plus the SHA-256 of every file, on the phone
# Run in Git Bash. Environment: SET (default C:/watchos-hosted/image/24S118-phone), SCRATCH (D:/asoft-android/tmp-watch-app),
# ADB (default adb), SERIAL (adb -s; needed when more than one device is there), PART_MIB (default 1024).
# PKG (the app, default com.asoft.ios.watch), APP (its folder under the app's data, default files/hostedwatch) and TMPD (its staging
# folder on the phone) are the watch's; tools/ios16/put-ios16-set.sh runs this script with iOS 16's.
# How a file goes: cut on the PC into parts of 1 GiB (dd, one part on SCRATCH at a time), each pushed to
# /data/local/tmp/asoft-watchapp/part (this app's own staging folder), its SHA-256 compared on the phone, appended by run-as to
# <name>.part in the app's folder, and the staging file emptied at once. The finished file's SHA-256 is read on the phone and must be
# the manifest's before it gets its name (a rename inside the folder). A file already there with the right hash is kept.
# Stops, before a part is pushed, when /data would be left with under 2.5 GiB (the part and its append both count) or D: with under 8 GB.
# No adb kill-server or start-server, no su; every adb call has its stdin from /dev/null.
export MSYS_NO_PATHCONV=1
export MSYS2_ARG_CONV_EXCL='*'
PKG=${PKG:-com.asoft.ios.watch}
ADB=${ADB:-adb}
SET=${SET:-C:/watchos-hosted/image/24S118-phone}
SCRATCH=${SCRATCH:-D:/asoft-android/tmp-watch-app}
PART_MIB=${PART_MIB:-1024}
TMPD=${TMPD:-/data/local/tmp/asoft-watchapp}
APP=${APP:-files/hostedwatch}
IMG=$APP/image
FLOOR=$((5 * 512 * 1024 * 1024))          # 2.5 GiB left on /data
D_FLOOR=8000000000                         # 8 GB left on D:
PART=$((PART_MIB * 1048576))
FAKE_DF_D=${FAKE_DF_D:-}                   # tests: a fixed free figure of the scratch volume (bytes)

die() { echo "put-watch-set: $*" >&2; exit 1; }

# every adb call: stdin from /dev/null
a() { "$ADB" ${SERIAL:+-s "$SERIAL"} "$@" </dev/null; }
# a command on the phone as the shell user / as the app (one string for the phone's own shell, no single quote in it)
ph() { a shell "$1" | tr -d '\r'; }
ra() { a shell "run-as $PKG sh -c '$1'" | tr -d '\r'; }
ra_ok() { a shell "run-as $PKG sh -c '$1 && echo OKAY'" | tr -d '\r' | tail -n 1 | grep -qx OKAY; }

free_data() {            # bytes free on the phone's /data
  local line; line=$(ph "df -k /data" | tail -n 1)
  set -- $line
  [ -n "${4:-}" ] && [ "$4" -ge 0 ] 2>/dev/null || die "cannot read df -k /data ($line)"
  echo $(($4 * 1024))
}
free_scratch() {         # bytes free where one part lives on the PC
  if [ -n "$FAKE_DF_D" ]; then echo "$FAKE_DF_D"; return; fi
  local line; line=$(df -k "$SCRATCH" | tail -n 1)
  set -- $line
  echo $(($4 * 1024))
}
need_room() {            # $1: the part's size; stops the run when the floors would be crossed
  local len=$1 f
  f=$(free_data) || exit 1
  if [ $((f - 2 * len)) -lt $FLOOR ]; then
    die "stopped: /data has $((f / 1048576)) MiB free; a part of $((len / 1048576)) MiB and its append need room for twice that and must leave 2.5 GiB. Free some room and run it again (finished files are kept)."
  fi
  f=$(free_scratch)
  if [ $((f - len)) -lt $D_FLOOR ]; then
    die "stopped: the volume of $SCRATCH has $((f / 1000000)) MB free; a part needs $((len / 1000000)) MB and 8000 MB must stay."
  fi
}

# the manifest's lines "path size sha256", from the manifest file $1
listing() { python -I -c 'import json,sys
for e in json.load(open(sys.argv[1]))["files"]: print(e["path"], e["size"], e["sha256"])' "$(cygpath -m "$1" 2>/dev/null || echo "$1")" | tr -d '\r'; }

app_sha() { ra "sha256sum $1 2>/dev/null" | cut -d' ' -f1; }
app_size() { ra "stat -c %s $1 2>/dev/null"; }

# put_file SRC RELPATH SIZE SHA: SRC on the PC to RELPATH under files/hostedwatch/image
put_file() {
  local src=$1 rel=$2 size=$3 want=$4 dst="$IMG/$2" have off=0 len n=0 psha qsha got
  [ -f "$src" ] || die "no $src"
  [ "$(stat -c %s "$src")" = "$size" ] || die "$src is $(stat -c %s "$src") bytes, the manifest says $size"
  have=$(app_sha "$dst")
  if [ "$have" = "$want" ]; then echo "kept   $rel"; return 0; fi
  ra "mkdir -p $(dirname "$dst")" >/dev/null
  ra "rm -f $dst.part" >/dev/null
  mkdir -p "$SCRATCH" || die "cannot make $SCRATCH"
  echo "put    $rel ($((size / 1048576)) MiB)"
  while [ $off -lt "$size" ] || [ $n -eq 0 ]; do
    len=$((size - off)); [ $len -gt $PART ] && len=$PART
    need_room $len
    dd if="$src" of="$SCRATCH/part" bs=1048576 skip=$((off / 1048576)) count=$(((len + 1048575) / 1048576)) 2>/dev/null || die "dd failed for $rel at $off"
    [ "$(stat -c %s "$SCRATCH/part")" = "$len" ] || die "the part of $rel at $off is not $len bytes"
    psha=$(sha256sum "$SCRATCH/part" | cut -d' ' -f1)
    ph "mkdir -p $TMPD" >/dev/null
    a push "$SCRATCH/part" "$TMPD/part" >/dev/null || die "adb push failed for $rel at $off"
    qsha=$(ph "sha256sum $TMPD/part" | cut -d' ' -f1)
    [ "$psha" = "$qsha" ] || { ph ": > $TMPD/part" >/dev/null; die "the part of $rel at $off arrived as $qsha, not $psha"; }
    ra_ok "cat $TMPD/part >> $dst.part" || { ph ": > $TMPD/part" >/dev/null; die "the app could not read $TMPD/part or write $dst.part (run-as $PKG: is the debug app installed and has it been opened once?)"; }
    ph ": > $TMPD/part" >/dev/null           # emptied at once
    rm -f "$SCRATCH/part"
    off=$((off + len)); n=$((n + 1))
    got=$(app_size "$dst.part")
    [ "$got" = "$off" ] || die "$dst.part is $got bytes after the part at $off, expected $off"
  done
  got=$(app_sha "$dst.part")
  if [ "$got" != "$want" ]; then
    ra "rm -f $dst.part" >/dev/null
    die "$rel: SHA-256 on the phone is $got, the manifest says $want; the file was removed"
  fi
  ra_ok "mv $dst.part $dst" || die "cannot name $dst"
  echo "ok     $rel sha256 $want"
}

# put_text SRC RELPATH: a small file, replaced as a whole (its hash checked on the phone)
put_small() {
  local src=$1 rel=$2 want size; want=$(sha256sum "$src" | cut -d' ' -f1); size=$(stat -c %s "$src")
  put_file "$src" "$rel" "$size" "$want"
}

install_manifest() {     # $1: manifest.json or manifest.addon.json of the set, installed as image/manifest.json
  local src="$SET/$1" want got
  [ -f "$src" ] || die "no $src"
  want=$(sha256sum "$src" | cut -d' ' -f1)
  [ "$(app_sha "$IMG/manifest.json")" = "$want" ] && { echo "kept   manifest.json ($1)"; return 0; }
  ph "mkdir -p $TMPD" >/dev/null
  a push "$src" "$TMPD/manifest" >/dev/null || die "adb push failed for $1"
  ra_ok "mkdir -p $IMG && cat $TMPD/manifest > $IMG/manifest.json.new" || die "the app cannot write the manifest"
  ph ": > $TMPD/manifest" >/dev/null
  got=$(app_sha "$IMG/manifest.json.new")
  [ "$got" = "$want" ] || { ra "rm -f $IMG/manifest.json.new" >/dev/null; die "manifest arrived as $got, not $want"; }
  ra_ok "mv $IMG/manifest.json.new $IMG/manifest.json" || die "cannot name manifest.json"
  echo "ok     manifest.json = $1 sha256 $want"
}

check_phone() {
  local out
  out=$(a shell "run-as $PKG id" 2>&1 | tr -d '\r')
  case "$out" in *uid=*) ;; *) die "run-as $PKG does not work: $out (install the debug APK of com.asoft.ios.watch first)";; esac
  [ -f "$SET/manifest.json" ] || die "no set in $SET (tools/watch/make-watch-set.sh makes it)"
}

cmd_put() {
  check_phone
  local path size sha rest
  while read -r path size sha; do
    put_file "$SET/$path" "$path" "$size" "$sha"
  done < <(listing "$SET/manifest.json")
  install_manifest manifest.json
  ra "mkdir -p $APP/run/data $APP/run/session $APP/out" >/dev/null
  echo "done: the set is in $APP/image of $PKG"
}

cmd_addon_in() {
  check_phone
  local path size sha
  while read -r path size sha; do
    case "$path" in
      kernel.kc.gpuaddon|kernel.kc.gpuaddon.cdhashes) put_file "$SET/addon/$path" "$path" "$size" "$sha";;
    esac
  done < <(listing "$SET/manifest.addon.json")
  install_manifest manifest.addon.json
  echo "done: the Metal add-on is in; the next start loads it (engine log: gpuaddon lines)"
}

cmd_addon_out() {
  check_phone
  install_manifest manifest.json
  ra "rm -f $IMG/kernel.kc.gpuaddon $IMG/kernel.kc.gpuaddon.cdhashes" >/dev/null
  echo "done: the add-on is out; the next start is the 2D baseline"
}

cmd_status() {   # $1 non-empty: hash every file on the phone
  check_phone
  local path size sha got bad=0 which installed="" have
  have=$(app_sha "$IMG/manifest.json")
  for which in manifest.json manifest.addon.json; do
    [ -f "$SET/$which" ] || continue
    [ "$have" = "$(sha256sum "$SET/$which" | cut -d' ' -f1)" ] && installed=$which
  done
  [ -n "$installed" ] || die "the manifest in the app's folder is none of the set's (sha256 '$have'): run put"
  echo "manifest.json in the app is $installed"
  while read -r path size sha; do
    if [ -n "${1:-}" ]; then
      got=$(app_sha "$IMG/$path")
      if [ "$got" = "$sha" ]; then echo "ok     $path"; else echo "WRONG  $path ($got)"; bad=1; fi
    else
      got=$(app_size "$IMG/$path")
      if [ "$got" = "$size" ]; then echo "ok     $path $size"; else echo "WRONG  $path ($got, expected $size)"; bad=1; fi
    fi
  done < <(listing "$SET/$installed")
  for path in kernel.kc.gpuaddon kernel.kc.gpuaddon.cdhashes; do
    [ -n "$(app_size "$IMG/$path")" ] && echo "add-on file there: $path"
  done
  return $bad
}

case "${1:-}" in
  put) cmd_put;;
  addon-in) cmd_addon_in;;
  addon-out) cmd_addon_out;;
  status) cmd_status;;
  verify) cmd_status sha;;
  *) sed -n '2,8p' "$0"; exit 2;;
esac
