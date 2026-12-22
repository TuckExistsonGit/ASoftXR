#!/bin/bash
# shot7.sh RUN [SECONDS]: record what the guest shows, as PNGs in D:\ios7\hosted\shots (one client at a time)
mkdir -p /mnt/d/ios7/hosted/shots
for i in $(seq 400); do [ -S /mnt/ios7-run/$1/session/display.sock ] && break; sleep 1; done
exec timeout ${2:-300} python3 /root/wt/scan10-ios16-kernel/kernel/hosted-patches/display/display-capture.py --session /mnt/ios7-run/$1/session --out /mnt/d/ios7/hosted/shots/$1 --every 4
