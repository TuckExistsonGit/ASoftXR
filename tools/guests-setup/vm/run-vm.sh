#!/bin/bash
# run-vm.sh seed|kernel LABEL [env: SYSTEM=watch|ios16, VM_RAM_MIB=2048 VM_CPUS=4 OUTDIR=... INPUTS=... OSIMG= SYSIMG= ...]
# A hostedwatch / hosted16 job in the app's own helper VM (its Image.gz + initrd.gz: its apfs-fuse, python, tar, job-run.sh),
# QEMU TCG on this PC, with the disks the app gives (in = in.tar, out = raw, scratch = qcow2 with serial scratch, d0 = os.img
# read-only, d1 = systemos.img for iOS 16), -nic none: the command line of Helper.run without the memfd and the native engine.
# Not the phone (x86 host, TCG): the times say nothing about the S25. Run in WSL as a file (the lock is not needed: no compile).
# Run folder: $BASE/run-LABEL (removed at the end unless KEEP=1; the result stays in $BASE/result-LABEL).
set -euo pipefail
MODE=$1
LABEL=$2
SYSTEM=${SYSTEM:?SYSTEM=watch or ios16}
HERE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
WT=${WT:-/mnt/d/asoft-android/wt/guests-setup}
ASSETS=${ASSETS:-/mnt/d/asoft-android/wt/release-0.1.8/app/src/main/assets/helper}
BASE=${BASE:-/mnt/d/asoft-android/tmp-guests-setup/runs}
KITS=${KITS:-/mnt/d/asoft-android/tmp-guests-setup/kits/out}
RAM=${VM_RAM_MIB:-2048}
CPUS=${VM_CPUS:-4}
PY="python3 -I -B -X utf8"
RUN=$BASE/run-$LABEL
RES=$BASE/result-$LABEL
mkdir -p "$BASE"
rm -rf "${RUN:?}" "${RES:?}"
mkdir -p "$RUN/out" "$RES"
cp "$ASSETS/Image.gz.bin" "$RUN/Image.gz"
cp "$ASSETS/initrd.gz.bin" "$RUN/initrd.gz"
case $SYSTEM in
watch) STEM=hostedwatch BUILD=24S118 ;;
ios16) STEM=hosted16 BUILD=20H392 ;;
*) echo "SYSTEM=watch or ios16"; exit 2 ;;
esac
DISKS=()
EXTRA=()
case $MODE in
seed)
	JOB=${JOB:-$WT/setup/phone/jobs/$STEM-seed.sh}
	KIT=${KIT:-$KITS/$STEM-kit-$BUILD}
	: "${VARS:?VARS: --var KEY=VALUE ... of the seed block}"
	OSIMG=${OSIMG:?OSIMG: the raw OS image}
	INPUTS=${INPUTS:?INPUTS: folder with devicetree.bin}
	ARGS=($VARS --disk 'd0 os.img' --scratch seedwork --extra "inputs/devicetree.bin=$INPUTS/devicetree.bin"
		--job-out seedwork/data.seed --job-out seedwork/seed.json --job-out seedwork/hook-info.json --job-out seedwork/tweaks.json
		--job-out seedwork/sums.txt --job-out seedwork/identity.adt --job-out seedwork/overlay)
	DISKS=(-drive "file=$OSIMG,format=raw,if=none,id=d0,readonly=on" -device virtio-blk-device,drive=d0,serial=d0)
	if [ "$SYSTEM" = ios16 ]; then
		SYSIMG=${SYSIMG:?SYSIMG: the SystemOS image}
		ARGS+=(--disk 'd1 systemos.img')
		DISKS+=(-drive "file=$SYSIMG,format=raw,if=none,id=d1,readonly=on" -device virtio-blk-device,drive=d1,serial=d1)
	fi
	OUTSIZE=2G
	SCRATCH=${SCRATCH:-8G}
	;;
kernel)
	JOB=${JOB:-$WT/setup/phone/jobs/$STEM-kernel.sh}
	KIT=${KIT:-$KITS/$STEM-kernel-kit-$BUILD-TESTONLY}
	IM4P=${IM4P:?IM4P: the iOS 27.0.1 kernelcache member kernelcache.release.v54}
	KC_SHA=${KC_SHA:-349c4692a6a85df0d396681f28d2d48dc04b95c6d60df0f94d84501e3d0c57e3}
	ARGS=(--var BUILD=24A446 --var "KERNELCACHE_SHA256=$KC_SHA"
		--scratch kwork --job-out kwork/kernel.kc --job-out kwork/kernel.kc.hashes --job-out kwork/kernel.kc.binds.summary
		--job-out kwork/sums.txt --extra "inputs/kernelcache.im4p=$IM4P")
	OUTSIZE=512M
	SCRATCH=4G
	;;
*) echo "seed or kernel"; exit 2 ;;
esac
[ -z "${NO_KIT_SUMS:-}" ] || ARGS+=(--no-kit-sums)
[ -z "${DAMAGE:-}" ] || ARGS+=(--damage "$DAMAGE")
$PY "$HERE/mk_intar.py" --kit "$KIT.tar" --kitjson "$KIT.json" --prelude "$WT/setup/phone/prelude.sh" --job "$JOB" \
	--out "$RUN/in.tar" --before-prelude "$HERE/sampler.sh" "${ARGS[@]}"
truncate -s "$OUTSIZE" "$RUN/out.raw"
qemu-img create -q -f qcow2 "$RUN/scratch.qcow2" "$SCRATCH"
t0=$(date +%s.%N)
timeout 10800 qemu-system-aarch64 -M virt,gic-version=3 -cpu cortex-a76 -smp "$CPUS" -m "${RAM}M" \
	-accel "tcg,thread=multi,tb-size=512" -kernel "$RUN/Image.gz" -initrd "$RUN/initrd.gz" \
	-append "console=ttyAMA0 loglevel=4 asoft.job=run" \
	-display none -monitor none -parallel none -no-reboot -nic none -serial "file:$RUN/serial.txt" \
	-drive "file=$RUN/in.tar,format=raw,if=none,id=in,readonly=on" -device virtio-blk-device,drive=in,serial=in \
	-drive "file=$RUN/out.raw,format=raw,if=none,id=out,cache=unsafe" -device virtio-blk-device,drive=out,serial=out \
	-drive "file=$RUN/scratch.qcow2,format=qcow2,if=none,id=scratch,cache=unsafe" -device virtio-blk-device,drive=scratch,serial=scratch \
	"${DISKS[@]}" 2> "$RUN/qemu-stderr.txt" &
qpid=$!
echo "$qpid" > "$BASE/qemu-$LABEL.pid"
peak_kb=0
while kill -0 "$qpid" 2> /dev/null; do
	kb=$(awk '/^VmHWM/ {print $2}' "/proc/$qpid/status" 2> /dev/null || echo 0)
	[ "${kb:-0}" -le "$peak_kb" ] || peak_kb=$kb
	sleep 10
done
set +e
wait "$qpid"
qrc=$?
set -e
rm -f "$BASE/qemu-$LABEL.pid"
vm_s=$(awk -v a="$t0" -v b="$(date +%s.%N)" 'BEGIN { printf "%.1f", b - a }')
cp "$RUN/serial.txt" "$RES/console.txt"
scratch_disk=$(qemu-img info "$RUN/scratch.qcow2" | awk '/^disk size/ {print $3, $4}')
{
	echo "label $LABEL system $SYSTEM mode $MODE ram_mib $RAM vcpus $CPUS qemu_exit $qrc vm_seconds $vm_s"
	echo "qemu VmHWM_mib $((peak_kb / 1024)) scratch_qcow2_disk_size '$scratch_disk'"
	grep -a '^ASOFT: memsample' "$RUN/serial.txt" | awk '{a=$3; if (min == "" || a < min) min = a; used = $4 - a; if (used > max) max = used; t = $4} END {printf "guest MemAvailable min %d MiB of %d MiB (max used %d MiB), %d samples\n", min, t, max, NR}'
} | tee "$RES/stats.txt"
grep -a -E 'ASOFT: (helper up|disk|done|out)|hostedwatch|hosted16|hosted27|== step' "$RUN/serial.txt" | tail -60 || true
if ! grep -aq '^ASOFT: done 0' "$RUN/serial.txt"; then
	echo "THE VM JOB ENDED WITH: $(grep -a '^ASOFT: done' "$RUN/serial.txt" | tail -1)"
	[ -z "${KEEP:-}" ] && rm -rf "${RUN:?}"
	exit 1
fi
bytes=$(sed -n 's/^ASOFT: out \([0-9]*\).*/\1/p' "$RUN/serial.txt" | tail -1)
[ -n "$bytes" ] || { echo "no 'ASOFT: out'"; exit 1; }
head -c "$bytes" "$RUN/out.raw" > "$RES/out.tar"
rm -rf "${RUN:?}"
tar -tvf "$RES/out.tar"
tar -xf "$RES/out.tar" -C "$RES"
rm -f "$RES/out.tar"
find "$RES" -type f ! -name console.txt ! -name stats.txt -exec sha256sum {} \; | sed "s#$RES/##"
echo "VM RUN DONE"
