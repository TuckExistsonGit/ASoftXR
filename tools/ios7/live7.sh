#!/bin/bash
# live7.sh RUN: the set as it is; stays up (at most 15 minutes) and takes the steps written into D:\ios7\hosted\cmd7.txt; "stop" ends it
R=$1; rm -f /mnt/d/ios7/hosted/shots/$R-*.png; cd /mnt/d/ios7/tools; rm -f /tmp/stop7
mountpoint -q /mnt/ios7-run || { mkdir -p /mnt/ios7-run; mount -o loop /mnt/d/ios7/hosted/rundisk.img /mnt/ios7-run || exit 1; }
bash shot7.sh $R 1800 > /mnt/d/ios7/hosted/shots/$R.log 2>&1 &
python3 -u touch7.py $R live > /mnt/d/ios7/hosted/shots/$R-touch.log 2>&1 &
[ -n "$NEWSET" ] && { bash go7.sh || exit 1; }      # NEWSET=1: patches -> set first (go7.sh without a run only makes the set)
SETS="--set input-socket=1 ${MORE:-}" FROM=${FROM:-none} TIMEOUT=${TIMEOUT:-900} bash run7h.sh $R asoft-exec-log=1 asoft-exit-log=1 ${WORDS:-}
