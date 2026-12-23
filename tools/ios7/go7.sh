#!/bin/bash
# patches -> set (made anew by asoft-setup, ~25 s) -> boot:  go7.sh RUN [boot args]       GEN=--gl (default) uses our GL engine; GEN= leaves Apple's
set -e
cd /mnt/d/ios7/patch
C=clang-18; O=/root/ios7
$C -target arm64-apple-ios7.0 -c pthread.s -o $O/pt.o; $C -target arm64-apple-ios7.0 -c align.s -o $O/align.o; $C -target arm64-apple-ios7.0 -c sock.s -o $O/sock.o; $C -target arm64-apple-ios7.0 -c rtc.s -o $O/rtc.o
F="-target arm64-apple-ios7.0 -Os -fno-stack-protector -ffreestanding -fno-asynchronous-unwind-tables"
$C $F -c dyld_sr.c -o $O/sr.o; $C $F -c reply.c -o $O/reply.o; $C $F -c spawn.c -o $O/spawn.o; $C $F -c msg.c -o $O/msg_k.o; $C $F -DDYLD -c msg.c -o $O/msg_d.o
$C $F -fno-builtin -fno-jump-tables -DA7_TASK_SELF=0x18e8a4130 -DA7_VM_ALLOCATE=0x18e27b47c -DA7_VM_DEALLOCATE=0x18e279df8 -DA7_GET=0x1825ec9e0 ${PROBE:+-DA7_PROBE -DA7_SQLITE_ERRMSG=0x18df0f240 -DA7_SQLITE_ERRCODE=0x18df119ec -Oz} -c props.c -o $O/props.o
python3 gen7.py /mnt/d/ios7/hosted/base.tar $O/cache patches-11D257.json $O/sr.o $O/pt.o ${GEN---gl} ${PROBE:+--probe} ${LDBG:+--launchd-debug}
[ $# -gt 0 ] && rm -rf "/mnt/ios7-run/$1"
bash ../tools/mk7.sh /mnt/ios7-run/set7 | grep -E "error|ios7-set" | cut -c1-150
if [ $# -gt 0 ]; then bash ../tools/run7h.sh "$@"; fi
