#!/bin/bash
# Boot the iOS 7.1.2 hosted set (/mnt/ios7-run/set7) on the hosted iOS 27 kernel (the iOS 16 build k6), PC, qemu-aarch64.
ulimit -i 400000   # the signal quota is counted per user; another session's soak can fill it (timer_create: Try again)
#   run7h.sh NAME [extra boot args...]
# Data store: a sparse copy of builder B's store (its volume already carries var.tar's seed marker).
# Ends on panic, on the engine's exit, or at TIMEOUT (TERM to its own PID). Under flock /root/asoft-build.lock.
set -euo pipefail
NAME=$1; shift
ADD="$*"
SET=/mnt/ios7-run/set7
RUN=/mnt/ios7-run/$NAME
KERNEL=${KERNEL:-/root/asoft-watch/stale16-out/jobctl/work/kernel.kc}
XNUHOST=${XNUHOST:-/root/wt/ios7-engine/runtime/xnuhost/build/android/xnuhost}
QEMU=${QEMU:-/root/ios7/qemu-aarch64}
TIMEOUT=${TIMEOUT:-600}
[ ! -e "$RUN" ] || { echo "$RUN exists"; exit 1; }
mkdir -p "$RUN/data" "$RUN/session"
FROM=${FROM:-/mnt/ios7-run/bB}      # the run whose Data store this one starts from (bB: empty; one that has been through the first start: quicker)
[ "$FROM" = none ] || cp --sparse=always "$FROM/data/data.img" "$RUN/data/data.img"      # none: an empty folder, as the app gives it; the set's data.seed fills it
cp "$FROM/data/unique-chip-id" "$RUN/data/" 2>/dev/null || true
# the PC's own; iOS 7's switches come from the engine (config.c xh_ios7_boot_args)
ARGS="debug=0x14e serial=3 -v kt_fixed_zones=120 -no_slto_panic ml-timeout-lock-panic-scale=40 tlto_us=0 armcpu-self-ipi=1 armcpu-spi-ipi=1 use_contiguous_hint=0 interrupt-masked-debug-mode=0 sched_preemption_disable_debug_mode=0 wdt=-1 sheng-smp=1 oneios-data-wait=3000 asoft-display-ppi=326 $ADD"
L=$RUN/xnuhost.log
exec 9>/root/asoft-build.lock
echo "waiting for the build lock $(date +%T)"; flock 9; echo "lock taken $(date +%T)"
choom -n 700 -- timeout -s TERM -k 10 "$TIMEOUT" "$QEMU" -cpu cortex-a710 "$XNUHOST" --mode bench --image "$SET" --kernel "$KERNEL" \
  --data "$RUN/data" --session "$RUN/session" --cpus 4 --ram 3G --display shm --width 640 --height 1136 --no-input ${SETS:-} \
  --set clusters=EEPPPP --set baseband=off --boot-args "$ARGS" >"$L" 2>&1 </dev/null &
PID=$!
echo "qemu pid $PID"
t0=$SECONDS
while kill -0 $PID 2>/dev/null; do
  sleep 10
  # UNTIL: stop (and give the lock back) this many seconds, UNTIL_MORE, after a line of the log matches
  [ -n "${UNTIL:-}" ] && grep -aqE "$UNTIL" "$L" && { sleep "${UNTIL_MORE:-20}"; echo "UNTIL matched at $((SECONDS-t0)) s"; break; }
  [ -e /tmp/stop7 ] && { rm -f /tmp/stop7; echo 'stopped by hand'; break; }
  grep -a -q 'panic(' "$L" && { echo "PANIC at $((SECONDS-t0)) s"; sleep 8; break; }
done
kill -TERM $PID 2>/dev/null || true
for i in $(seq 30); do kill -0 $PID 2>/dev/null || break; sleep 1; done
kill -0 $PID 2>/dev/null && { echo "still alive, KILL"; kill -KILL $PID; }
echo "=== key lines"; grep -a -nE 'panic\(|xnuhost E|OneiOS Data|asoft:|launchd|dyld|initproc|AMFI|trust|code sign' "$L" | head -60 | cut -c1-260
echo "=== tail"; tail -15 "$L" | cut -c1-260
echo "done $(date +%T)"
