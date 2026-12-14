#!/bin/bash
# What the engine really passes to the iOS 16 kernel, from the phone set and the app's own command line, against the PC run i10's
# "placed:" line (C:\watchos-hosted\i16\logs\i10.log). Run in WSL (distro ios-emu), root; the run disk /mnt/asoft-run must be mounted.
#   check-bootargs.sh [ENGINE]   ENGINE: the engine file (default: the libxnuhost.so the APK carries (the one engine), run under qemu-aarch64 as the
#                                PC runs do)
# It starts the engine as the app does (HostedRun.command: --mode overlay, the same --set list, the zone joined with the app's words),
# waits for the "placed:" line (about a quarter of a second after the start), stops the run by its own PID, and compares that line,
# with the run-specific parts taken out, to i10's. Exit 0: equal (the zone is Europe/Istanbul in both).
set -u
ENGINE=${1:-/mnt/d/asoft-android/wt/guests-020/app/src/oneios/jniLibs/arm64-v8a/libxnuhost.so}
IMAGE=${IMAGE:-/mnt/d/watchos-hosted/image/20H392-phone}
I10=${I10:-/mnt/c/watchos-hosted/i16/logs/i10.log}
QEMU=${QEMU:-/root/work/qemu-build/qemu-11.1.3/b/qemu-aarch64}
RUN=/mnt/asoft-run/i16/chk-$$
ZONE=${ZONE:-Europe/Istanbul}
mountpoint -q /mnt/asoft-run || { echo "run disk not mounted"; exit 2; }
mkdir -p $RUN/data $RUN/session
"$QEMU" -cpu cortex-a710 "$ENGINE" --session-abi 1 --mode "${MODE:-overlay}" --image "$IMAGE" --data $RUN/data --session $RUN/session --ram 3072M \
  --display shm --no-input --set input-socket=1 --set cpus=4 --set clusters=EEPPPP --set baseband=off --set gpu=2d \
  --set "boot-args-add=asoft-timezone=$ZONE asoft-exec-log=1 asoft-exit-log=1 asoft-display-ppi=458" > $RUN/xnuhost.log 2>&1 &
PID=$!
for i in $(seq 1 60); do grep -a -q 'xnuhost I placed:' $RUN/xnuhost.log && break; kill -0 $PID 2>/dev/null || break; sleep 1; done
sleep 1; kill -TERM $PID 2>/dev/null; sleep 3; kill -0 $PID 2>/dev/null && kill -KILL $PID
wait $PID 2>/dev/null
got=$(grep -a 'xnuhost I placed:' $RUN/xnuhost.log | head -1 | sed 's/.*boot-args "//; s/"$//')
want=$(grep -a 'xnuhost I placed:' "$I10" | head -1 | sed 's/.*boot-args "//; s/"$//')
echo "$got" > /tmp/bootargs-app.txt; echo "$want" > /tmp/bootargs-i10.txt
echo "app : $got"; echo "i10 : $want"
echo "app: ${#got} characters; i10: ${#want} characters"
grep -a -E "ios16:|wifi|baseband|display: shm|memory: the guest gets|xnuhost E|refus" $RUN/xnuhost.log | head -12 | cut -c1-260
rm -rf $RUN
if [ -n "$got" ] && [ "$got" = "$want" ]; then echo "EQUAL"; exit 0; fi
echo "DIFFERENT"; exit 1
