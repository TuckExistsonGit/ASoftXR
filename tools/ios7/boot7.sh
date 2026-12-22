#!/bin/bash
# boot7.sh RUN [touch7.py steps...]: patches -> set -> boot from an empty data folder with the recorder and the touches; stops after the last step (or after 330 s)
R=$1; shift; cd /mnt/d/ios7/tools; rm -f /tmp/stop7
bash shot7.sh $R 1500 > /mnt/d/ios7/hosted/shots/$R.log 2>&1 &
python3 touch7.py $R "$@" > /mnt/d/ios7/hosted/shots/$R-touch.log 2>&1 &
SETS="--set input-socket=1" FROM=none TIMEOUT=${TIMEOUT:-330} bash go7.sh $R asoft-exec-log=1 asoft-exit-log=1
