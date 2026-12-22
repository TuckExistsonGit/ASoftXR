#!/bin/bash
# gl7.sh : our GL engine (GLAsoft7) against the a7gl archive, into the set's slot 0
cd /root/wt/ios7-shim/userland/shim7/gl
bash build.sh ios > /tmp/gl7.out 2>&1 || { grep -aE "error|ndefined|ld:" /tmp/gl7.out | cut -c1-240 | head; exit 1; }
tail -2 /tmp/gl7.out | cut -c1-160
llvm-nm-18 -gU /root/ios7/shim/gl/GLAsoft7 | grep -c gli
cp /root/ios7/shim/gl/GLAsoft7 /mnt/d/ios7/hosted/slots/slot0
