#!/bin/bash
# build the iOS 7 engine (own worktree) and run its portable test
cd /root/wt/ios7-engine/runtime/xnuhost
M="make -j6 NDK=/root/android-build/ndk SLIRP=/root/asoft-rootless/slirp-deps/prefix VIRGL=/root/oneios-sms-engine/engine/external/virglrenderer"
flock /root/asoft-build.lock $M build/android/xnuhost build/host/test_xnuhost > /tmp/eng7.log 2>&1 || { grep -E "error|\*\*\*" /tmp/eng7.log | grep -v "^/root/android" | head; exit 1; }
ASAN_OPTIONS=detect_leaks=0 timeout 100 build/host/test_xnuhost 2>&1 | grep -E "FAIL|checks"
