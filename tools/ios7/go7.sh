#!/bin/bash
# patches -> set -> boot:  go7.sh RUN [boot args]
set -e
cd /mnt/d/ios7/patch
C=clang-18; O=/root/ios7
$C -target arm64-apple-ios7.0 -Os -fno-stack-protector -ffreestanding -fno-asynchronous-unwind-tables -c dyld_sr.c -o $O/sr.o
$C -target arm64-apple-ios7.0 -c pthread.s -o $O/pt.o
F="-target arm64-apple-ios7.0 -Os -fno-stack-protector -ffreestanding -fno-asynchronous-unwind-tables"
$C $F -c reply.c -o $O/reply.o; $C $F -c msg.c -o $O/msg_k.o; $C $F -DDYLD -c msg.c -o $O/msg_d.o
python3 gen7.py /mnt/d/ios7/hosted/base.tar $O/cache patches-11D257.json $O/sr.o $O/pt.o $GEN
python3 ../tools/upd7.py /mnt/ios7-run/set7 /mnt/d/ios7/hosted/seed-A3
[ $# -gt 0 ] && bash ../tools/run7h.sh "$@"
