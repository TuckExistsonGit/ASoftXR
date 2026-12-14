#!/bin/bash
# Tests put-watch-set.sh against fake-adb.sh with a small made-up set and 1 MiB parts: put, status, verify, addon-in, addon-out,
# the room floors, and that every adb call has its stdin from /dev/null. Needs no phone and no adb.
#   sleep 30 | bash tools/watch/test-put-watch-set.sh      (a pipe on stdin: the stdin check is then a real one)
HERE=$(cd "$(dirname "$0")" && pwd)
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
export FAKE=$T/phone ADB=$HERE/fake-adb.sh PART_MIB=1 SET=$T/set SCRATCH=$T/scratch FAKE_DF_D=100000000000
mkdir -p "$SET/addon" "$FAKE"
head -c 3670016 /dev/urandom > "$SET/os.img"; head -c 5000 /dev/urandom > "$SET/kernel.kc"; head -c 1048576 /dev/urandom > "$SET/data.seed"
head -c 700 /dev/urandom > "$SET/addon/kernel.kc.gpuaddon"; echo "abc addons/x" > "$SET/addon/kernel.kc.gpuaddon.cdhashes"
python -I - "$(cygpath -m "$SET" 2>/dev/null || echo "$SET")" <<'PY'
import hashlib, json, os, sys
s = sys.argv[1]
def e(p, d):
    b = open(os.path.join(s, d, p) if d else os.path.join(s, p), 'rb').read()
    return {'path': p, 'size': len(b), 'sha256': hashlib.sha256(b).hexdigest()}
base = [e('os.img', ''), e('kernel.kc', ''), e('data.seed', '')]
json.dump({'format': 1, 'files': base}, open(os.path.join(s, 'manifest.json'), 'w'))
json.dump({'format': 1, 'files': base + [e('kernel.kc.gpuaddon', 'addon'), e('kernel.kc.gpuaddon.cdhashes', 'addon')]},
          open(os.path.join(s, 'manifest.addon.json'), 'w'))
PY
P=$HERE/put-watch-set.sh
IMGD=$FAKE/data/data/com.asoft.ios.watch/files/hostedwatch/image
fail=0
ok() { echo "PASS $1"; }
bad() { echo "FAIL $1"; fail=1; }
same() { cmp -s "$1" "$2"; }
bash "$P" put > "$T/put.log" 2>&1 && ok "put succeeds" || { bad "put succeeds"; cat "$T/put.log"; }
same "$SET/os.img" "$IMGD/os.img" && same "$SET/kernel.kc" "$IMGD/kernel.kc" && same "$SET/data.seed" "$IMGD/data.seed" && ok "files equal" || bad "files equal"
same "$SET/manifest.json" "$IMGD/manifest.json" && ok "manifest is the 2D one" || bad "manifest is the 2D one"
[ ! -e "$IMGD/os.img.part" ] && ok "no .part left" || bad "no .part left"
[ ! -s "$FAKE/data/local/tmp/asoft-watchapp/part" ] && ok "staging emptied" || bad "staging emptied"
grep -c 'sha256sum' "$FAKE/calls.log" >/dev/null && [ "$(grep -c 'push .*os.img\|push .*part' "$FAKE/calls.log")" -ge 4 ] && ok "os.img went in 4 parts" || bad "os.img went in 4 parts"
bash "$P" put 2>&1 | grep -q 'kept   os.img' && ok "second put keeps what is there" || bad "second put keeps what is there"
bash "$P" status > "$T/s.log" 2>&1 && grep -q 'manifest.json in the app is manifest.json' "$T/s.log" && ok "status" || { bad "status"; cat "$T/s.log"; }
bash "$P" verify > "$T/v.log" 2>&1 && ok "verify" || { bad "verify"; cat "$T/v.log"; }
bash "$P" addon-in > "$T/ai.log" 2>&1 && same "$SET/addon/kernel.kc.gpuaddon" "$IMGD/kernel.kc.gpuaddon" \
  && same "$SET/manifest.addon.json" "$IMGD/manifest.json" && ok "addon-in" || { bad "addon-in"; cat "$T/ai.log"; }
bash "$P" status 2>&1 | grep -q 'manifest.json in the app is manifest.addon.json' && ok "status after addon-in" || bad "status after addon-in"
bash "$P" addon-out > "$T/ao.log" 2>&1 && [ ! -e "$IMGD/kernel.kc.gpuaddon" ] && [ ! -e "$IMGD/kernel.kc.gpuaddon.cdhashes" ] \
  && same "$SET/manifest.json" "$IMGD/manifest.json" && ok "addon-out" || { bad "addon-out"; cat "$T/ao.log"; }
# a corrupted file in the app's folder is replaced, not kept
echo x >> "$IMGD/kernel.kc"
bash "$P" put 2>&1 | grep -q 'put    kernel.kc' && same "$SET/kernel.kc" "$IMGD/kernel.kc" && ok "a changed file is put again" || bad "a changed file is put again"
# the floors
rm -rf "$FAKE/data/data"
FAKE_FREE_KB=2000000 bash "$P" put > "$T/f.log" 2>&1; rc=$?
[ $rc -ne 0 ] && grep -q 'stopped: /data' "$T/f.log" && [ ! -e "$IMGD/os.img.part" ] && ok "stops under the /data floor" || { bad "stops under the /data floor"; cat "$T/f.log"; }
rm -rf "$FAKE/data/data"
FAKE_DF_D=5000000000 bash "$P" put > "$T/f2.log" 2>&1; rc=$?
[ $rc -ne 0 ] && grep -q 'must stay' "$T/f2.log" && ok "stops under the D: floor" || { bad "stops under the D: floor"; cat "$T/f2.log"; }
grep -v '^#' "$P" | grep -q 'kill-server\|start-server\| su ' && bad "no kill-server/start-server/su in the script" || ok "no kill-server/start-server/su in the script"
[ "$(grep -c '"\$ADB"' "$P")" = 1 ] && ok "one place calls adb, with stdin from /dev/null" || bad "one place calls adb"
[ $fail = 0 ] && echo "ALL PASS" || { echo "FAILED"; exit 1; }
