#!/bin/bash
# Tests put-ios16-set.sh against tools/watch/fake-adb.sh with a small made-up set and 1 MiB parts: put, status, verify, the room floors,
# iOS 16's package, folder and staging folder (and not the watch's), every adb call with its stdin from /dev/null. No phone, no adb.
#   sleep 30 | bash tools/ios16/test-put-ios16-set.sh      (a pipe on stdin: the stdin check is then a real one)
HERE=$(cd "$(dirname "$0")" && pwd)
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
export FAKE=$T/phone ADB=$HERE/../watch/fake-adb.sh PART_MIB=1 SET=$T/set SCRATCH=$T/scratch FAKE_DF_D=100000000000
mkdir -p "$SET/trust" "$SET/addon" "$FAKE"
head -c 1500000 /dev/urandom > "$SET/addon/kernel.kc.gpuaddon"; head -c 200 /dev/urandom > "$SET/addon/kernel.kc.gpuaddon.cdhashes"
head -c 3670016 /dev/urandom > "$SET/os.img"; head -c 2200000 /dev/urandom > "$SET/systemos.img"; head -c 5000 /dev/urandom > "$SET/kernel.kc"
head -c 1048576 /dev/urandom > "$SET/data.seed"; head -c 300 /dev/urandom > "$SET/trust/static.trustcache"
python -I - "$(cygpath -m "$SET" 2>/dev/null || echo "$SET")" <<'PY'
import hashlib, json, os, sys
s = sys.argv[1]
def e(p):
    b = open(os.path.join(s, p), 'rb').read()
    return {'path': p, 'size': len(b), 'sha256': hashlib.sha256(b).hexdigest()}
base = [e('os.img'), e('systemos.img'), e('kernel.kc'), e('data.seed'), e('trust/static.trustcache')]
json.dump({'format': 1, 'files': base}, open(os.path.join(s, 'manifest.json'), 'w'))
extra = []
for n, r in (('kernel.kc.gpuaddon', 'gpu-addon'), ('kernel.kc.gpuaddon.cdhashes', 'gpu-addon-cdhashes')):
    b = open(os.path.join(s, 'addon', n), 'rb').read()
    extra.append({'path': n, 'size': len(b), 'sha256': hashlib.sha256(b).hexdigest(), 'role': r})
json.dump({'format': 1, 'files': base + extra}, open(os.path.join(s, 'manifest.addon.json'), 'w'))
PY
P=$HERE/put-ios16-set.sh
IMGD=$FAKE/data/data/com.asoft.ios.sixteen/files/hosted16/image
fail=0
ok() { echo "PASS $1"; }
bad() { echo "FAIL $1"; fail=1; }
same() { cmp -s "$1" "$2"; }
bash "$P" put > "$T/put.log" 2>&1 && ok "put succeeds" || { bad "put succeeds"; cat "$T/put.log"; }
for f in os.img systemos.img kernel.kc data.seed trust/static.trustcache manifest.json; do same "$SET/$f" "$IMGD/$f" || bad "$f equal"; done
same "$SET/os.img" "$IMGD/os.img" && same "$SET/manifest.json" "$IMGD/manifest.json" && ok "files equal, manifest installed last"
[ -d "$FAKE/data/data/com.asoft.ios.sixteen/files/hosted16/run/data" ] && [ -d "$FAKE/data/data/com.asoft.ios.sixteen/files/hosted16/run/session" ] && ok "run folders made" || bad "run folders made"
[ ! -e "$FAKE/data/data/com.asoft.ios.watch" ] && [ ! -e "$FAKE/data/local/tmp/asoft-watchapp/part" ] && ok "nothing in the watch app's folders" || bad "nothing in the watch app's folders"
[ ! -s "$FAKE/data/local/tmp/asoft-sixteenapp/part" ] && ok "staging (asoft-sixteenapp) emptied" || bad "staging emptied"
[ "$(grep -c 'push .*asoft-sixteenapp/part' "$FAKE/calls.log")" -ge 7 ] && ok "images went in parts (os.img 4, systemos.img 3)" || bad "images went in parts"
bash "$P" put 2>&1 | grep -q 'kept   os.img' && ok "second put keeps what is there" || bad "second put keeps what is there"
bash "$P" status > "$T/s.log" 2>&1 && grep -q 'manifest.json in the app is manifest.json' "$T/s.log" && ok "status" || { bad "status"; cat "$T/s.log"; }
bash "$P" verify > "$T/v.log" 2>&1 && ok "verify" || { bad "verify"; cat "$T/v.log"; }
echo x >> "$IMGD/kernel.kc"
bash "$P" put 2>&1 | grep -q 'put    kernel.kc' && same "$SET/kernel.kc" "$IMGD/kernel.kc" && ok "a changed file is put again" || bad "a changed file is put again"
bash "$P" addon-in > "$T/ai.log" 2>&1 && same "$SET/addon/kernel.kc.gpuaddon" "$IMGD/kernel.kc.gpuaddon" && same "$SET/addon/kernel.kc.gpuaddon.cdhashes" "$IMGD/kernel.kc.gpuaddon.cdhashes" \
  && same "$SET/manifest.addon.json" "$IMGD/manifest.json" && ok "addon-in: the add-on's two files next to kernel.kc, manifest.addon.json installed" || { bad "addon-in"; cat "$T/ai.log"; }
bash "$P" status > "$T/s2.log" 2>&1 && grep -q 'manifest.json in the app is manifest.addon.json' "$T/s2.log" && grep -q 'add-on file there: kernel.kc.gpuaddon' "$T/s2.log" && ok "status with the add-on in" || { bad "status with the add-on in"; cat "$T/s2.log"; }
bash "$P" verify > "$T/v2.log" 2>&1 && ok "verify with the add-on in" || { bad "verify with the add-on in"; cat "$T/v2.log"; }
bash "$P" addon-out > "$T/ao.log" 2>&1 && [ ! -e "$IMGD/kernel.kc.gpuaddon" ] && [ ! -e "$IMGD/kernel.kc.gpuaddon.cdhashes" ] && same "$SET/manifest.json" "$IMGD/manifest.json" \
  && same "$SET/kernel.kc" "$IMGD/kernel.kc" && ok "addon-out: the add-on's files gone, manifest.json (2D) back, the rest kept" || { bad "addon-out"; cat "$T/ao.log"; }
rm -rf "$FAKE/data/data"
FAKE_FREE_KB=2000000 bash "$P" put > "$T/f.log" 2>&1; rc=$?
[ $rc -ne 0 ] && grep -q 'stopped: /data' "$T/f.log" && [ ! -e "$IMGD/os.img.part" ] && ok "stops under the /data floor" || { bad "stops under the /data floor"; cat "$T/f.log"; }
rm -rf "$FAKE/data/data"
FAKE_DF_D=5000000000 bash "$P" put > "$T/f2.log" 2>&1; rc=$?
[ $rc -ne 0 ] && grep -q 'must stay' "$T/f2.log" && ok "stops under the D: floor" || { bad "stops under the D: floor"; cat "$T/f2.log"; }
grep -v '^#' "$P" "$HERE/../watch/put-watch-set.sh" | grep -q 'kill-server\|start-server\| su ' && bad "no kill-server/start-server/su" || ok "no kill-server/start-server/su"
[ $fail = 0 ] && echo "ALL PASS" || { echo "FAILED"; exit 1; }
