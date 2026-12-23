#!/bin/bash
# Builder boot: the iOS 16.7.16 hosted set with another Data seed, so the hosted kernel formats an APFS Data volume and
# unpacks the seed into it (kernel hosted patch 0004). The store left behind is an APFS container holding the seed's tree.
#   builder7.sh NAME SEED.tar
# Set: /mnt/c/ios7-hosted/NAME (hard links of the iOS 16 set's images; the seed copied as data.seed; manifest edited).
# Run: /mnt/ios7-run/NAME/{data,session,xnuhost.log}. Stops (TERM to its own PID) WAIT seconds after the seed line,
# or at TIMEOUT. Runs under flock /root/asoft-build.lock (guest and builds never at once).
set -euo pipefail
NAME=$1 SEED=$2
SRC=/mnt/c/ios16-hosted/image/20H392
SET=/mnt/c/ios7-hosted/$NAME
RUN=/mnt/ios7-run/$NAME
KERNEL=${KERNEL:-/root/asoft-ios16/k6/kernel.kc}
XNUHOST=${XNUHOST:-/root/asoft-ios16/xnuhost-i16b}
QEMU=${QEMU:-/root/ios7/qemu-aarch64}
WAIT=${WAIT:-90} TIMEOUT=${TIMEOUT:-3600}
mountpoint -q /mnt/ios7-run || { echo "run disk not mounted"; exit 1; }
[ ! -e "$RUN" ] || { echo "$RUN exists"; exit 1; }
mkdir -p "$SET" "$RUN/data" "$RUN/session"
for f in os.img os.img.hashes systemos.img systemos.img.hashes app.img app.img.hashes; do
  [ -e "$SET/$f" ] || ln "$SRC/$f" "$SET/$f"
done
cp -r "$SRC/trust" "$SRC/overlay" "$SET/"
ln -sf "$SEED" "$SET/data.seed"   # not a copy: C: is short of room
python3 -I - "$SRC/manifest.json" "$SET/manifest.json" "$SET/data.seed" <<'PY'
import hashlib, json, sys, tarfile
src, dst, seed = sys.argv[1:4]
m = json.load(open(src))
h = hashlib.sha256()
size = 0
with open(seed, 'rb') as f:
    while True:
        b = f.read(1 << 22)
        if not b: break
        h.update(b); size += len(b)
n = sum(1 for _ in tarfile.open(seed))
for e in m['files']:
    if e['role'] == 'data-seed':
        e.update(size=size, sha256=h.hexdigest(), entries=n, added=0, changed=0)
m['id'] = 'ios7-builder'
json.dump(m, open(dst, 'w'), indent=2)
print('manifest: seed', size, h.hexdigest(), n, 'entries')
PY
ARGS="debug=0x14e serial=3 -v kt_fixed_zones=120 -no_slto_panic ml-timeout-lock-panic-scale=40 tlto_us=0 armcpu-self-ipi=1 armcpu-spi-ipi=1 use_contiguous_hint=0 interrupt-masked-debug-mode=0 sched_preemption_disable_debug_mode=0 wdt=-1 sheng-smp=1 oneios-data-wait=3000 asoft-display-ppi=458"
L=$RUN/xnuhost.log
exec 9>/root/asoft-build.lock
echo "waiting for the build lock $(date +%T)"; flock 9; echo "lock taken $(date +%T)"
choom -n 700 -- timeout -s TERM -k 10 "$TIMEOUT" "$QEMU" -cpu cortex-a710 "$XNUHOST" --mode bench --image "$SET" --kernel "$KERNEL" \
  --data "$RUN/data" --session "$RUN/session" --cpus 4 --ram 3G --display none --no-input \
  --set clusters=EEPPPP --set baseband=off --identity /root/asoft-ios16/identity.adt --boot-args "$ARGS" >"$L" 2>&1 </dev/null &
PID=$!
echo "qemu pid $PID"
t0=$SECONDS
while kill -0 $PID 2>/dev/null; do
  sleep 10
  if grep -a -q 'OneiOS Data: seed' "$L"; then
    grep -a 'OneiOS Data' "$L" | cut -c1-240
    echo "seed line at $((SECONDS-t0)) s; waiting $WAIT s for the volume to be written"
    sleep "$WAIT"; break
  fi
  grep -a -q 'panic(' "$L" && { echo "PANIC at $((SECONDS-t0)) s"; break; }
done
kill -TERM $PID 2>/dev/null || true
for i in $(seq 30); do kill -0 $PID 2>/dev/null || break; sleep 1; done
kill -0 $PID 2>/dev/null && { echo "still alive, KILL"; kill -KILL $PID; }
echo "=== OneiOS Data lines"; grep -a 'OneiOS Data\|panic(' "$L" | head -20 | cut -c1-240
echo "=== tail"; tail -5 "$L" | cut -c1-240
ls -ls "$RUN/data"
echo "done $(date +%T)"
