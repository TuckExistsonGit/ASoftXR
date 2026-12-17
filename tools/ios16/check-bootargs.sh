#!/bin/bash
# What the engine really passes to the iOS 16 kernel, from the phone set and the app's own command line, against the PC run i10's
# "placed:" line (C:\watchos-hosted\i16\logs\i10.log). Run in WSL (distro ios-emu), root; the run disk /mnt/asoft-run must be mounted.
#   check-bootargs.sh [ENGINE]   ENGINE: the engine file (default: the libxnuhost.so the APK carries (the one engine), run under qemu-aarch64 as the
#                                PC runs do)
#   METAL=1 check-bootargs.sh    the Metal variant: the set has the add-on (a temporary folder of links to the set's files, with
#                                kernel.kc.gpuaddon = the add-on in the set or its addon/ folder) and the run line has no gpu=2d, as the app's
#                                with the add-on. The line is then i10's with oneios-gpu-metal=0 gone and five words after allow_legacy_mach_msg=1:
#                                native-source-storage=1 vgpu-3d=1 droidvm-gpu-metal=1 asoft-memlimit=backboardd:900,*:96 oneios-iouc=backboardd,SpringBoard
# It starts the engine as the app does (HostedRun.command: --mode overlay, the same --set list, the zone joined with the app's words),
# waits for the "placed:" line (about a quarter of a second after the start), stops the run by its own PID, and compares that line,
# with the run-specific parts taken out, to i10's. Exit 0: equal (the zone is Europe/Istanbul in both).
set -u
ENGINE=${1:-/mnt/d/asoft-android/wt/guests-020/app/src/oneios/jniLibs/arm64-v8a/libxnuhost.so}
IMAGE=${IMAGE:-/mnt/d/watchos-hosted/image/20H392-phone}
I10=${I10:-/mnt/c/watchos-hosted/i16/logs/i10.log}
QEMU=${QEMU:-/root/work/qemu-build/qemu-11.1.3/b/qemu-aarch64}
RUN=/mnt/asoft-run/i16/chk-$$
METAL=${METAL:-0}
ZONE=${ZONE:-Europe/Istanbul}
mountpoint -q /mnt/asoft-run || { echo "run disk not mounted"; exit 2; }
mkdir -p $RUN/data $RUN/session
GPUSET="--set gpu=2d"
if [ "$METAL" = 1 ]; then
  A=${ADDON_FILE:-$IMAGE/kernel.kc.gpuaddon}; [ -f "$A" ] || A=$IMAGE/addon/kernel.kc.gpuaddon; [ -f "$A" ] || { echo "no add-on in $IMAGE"; exit 2; }
  mkdir -p $RUN/image; for f in "$IMAGE"/*; do case "$(basename "$f")" in addon|manifest.addon.json) ;; *) ln -s "$f" $RUN/image/;; esac; done
  ln -s "$A" $RUN/image/kernel.kc.gpuaddon; ln -s "$A.cdhashes" $RUN/image/kernel.kc.gpuaddon.cdhashes
  IMAGE=$RUN/image; GPUSET=""
fi
"$QEMU" -cpu cortex-a710 "$ENGINE" --session-abi 1 --mode "${MODE:-overlay}" --image "$IMAGE" --data $RUN/data --session $RUN/session --ram 3072M \
  --display shm --no-input --set input-socket=1 --set cpus=4 --set clusters=EEPPPP --set baseband=off $GPUSET \
  --set "boot-args-add=asoft-timezone=$ZONE asoft-exec-log=1 asoft-exit-log=1 asoft-display-ppi=458" > $RUN/xnuhost.log 2>&1 &
PID=$!
for i in $(seq 1 60); do grep -a -q 'xnuhost I placed:' $RUN/xnuhost.log && break; kill -0 $PID 2>/dev/null || break; sleep 1; done
sleep 1; kill -TERM $PID 2>/dev/null; sleep 3; kill -0 $PID 2>/dev/null && kill -KILL $PID
wait $PID 2>/dev/null
got=$(grep -a 'xnuhost I placed:' $RUN/xnuhost.log | head -1 | sed 's/.*boot-args "//; s/"$//')
want=$(grep -a 'xnuhost I placed:' "$I10" | head -1 | sed 's/.*boot-args "//; s/"$//')
# the set's conf (kernel k9, 0164) carries asoft-display-ready=1 after the PC runs' own words; i10 predates it
want=$(printf '%s' "$want" | sed 's/ oneios-data-wait=3000 / oneios-data-wait=3000 asoft-display-ready=1 /')
# the engine adds hidq_force_usage_pair=0xd0004 after oneios-hid16=1 (guests-fix-engine); i10 predates it
want=$(printf '%s' "$want" | sed 's/ oneios-hid16=1/ oneios-hid16=1 hidq_force_usage_pair=0xd0004/')
if [ "$METAL" = 1 ]; then
  want=$(printf '%s' "$want" | sed 's/ oneios-gpu-metal=0//; s/ allow_legacy_mach_msg=1/ allow_legacy_mach_msg=1 native-source-storage=1 vgpu-3d=1 droidvm-gpu-metal=1 asoft-memlimit=backboardd:900,*:96 oneios-iouc=backboardd,SpringBoard/')
  grep -a -E "ios16: Metal add-on|gpuaddon|gpu:" $RUN/xnuhost.log | head -6 | cut -c1-240
fi
echo "$got" > /tmp/bootargs-app.txt; echo "$want" > /tmp/bootargs-i10.txt
echo "app : $got"; echo "i10 : $want"
echo "app: ${#got} characters; expected: ${#want} characters (the kernel reads the whole line; kern.bootargs is clipped to 607 by asoft-bootargs-clip)"
[ ${#got} -lt 1000 ] || { echo "the line is 1000 characters or more"; exit 1; }
grep -a -E "ios16:|wifi|baseband|display: shm|memory: the guest gets|xnuhost E|refus" $RUN/xnuhost.log | head -12 | cut -c1-260
rm -rf $RUN
if [ -n "$got" ] && [ "$got" = "$want" ]; then echo "EQUAL"; exit 0; fi
# the engine's "placed:" log line is cut at about 900 characters (its log buffer), so a longer line is compared as far as the log goes
if [ -n "$got" ] && [ ${#got} -ge 880 ] && [ "${want:0:${#got}}" = "$got" ]; then echo "EQUAL as far as the log shows (${#got} of ${#want} characters; the engine's log line is cut)"; exit 0; fi
echo "DIFFERENT"; exit 1
