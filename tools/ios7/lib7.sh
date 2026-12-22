#!/bin/bash
# lib7.sh : host test of liba7, then the library itself into the set's slot 8; stops when the test fails
cd /root/wt/ios7-shim/userland/shim7
bash build.sh test > /tmp/t7.out 2>&1; tail -6 /tmp/t7.out | cut -c1-200
grep -q " 0 failed" /tmp/t7.out || exit 1
bash build.sh ios > /tmp/b7.out 2>&1 || { grep error /tmp/b7.out | cut -c1-200 | head; exit 1; }
cp /root/ios7/shim/liba7.dylib /mnt/d/ios7/hosted/slots/slot8 && tail -1 /tmp/b7.out
