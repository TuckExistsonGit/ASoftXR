#!/bin/bash
# Puts the iOS 16.7.16 set (make-ios16-set.sh made it) into the folder of the iOS 16 app, com.asoft.ios.sixteen, through run-as.
# It is tools/watch/put-watch-set.sh with iOS 16's package, folder, staging folder and set: the same parts, floors (2.5 GiB left on
# /data, 8 GB left on D:), hash checks and stdin from /dev/null. Commands: put, status, verify, addon-in, addon-out.
#   bash tools/ios16/put-ios16-set.sh put | status | verify | addon-in | addon-out
#   addon-in   the Metal add-on next to kernel.kc, then manifest.addon.json as manifest.json: the next start is offered 3D (the app then leaves out gpu=2d)
#   addon-out  manifest.json (2D) back, then the add-on's files removed: the next start is the 2D baseline
# Environment: SET (default D:/watchos-hosted/image/20H392-phone), SCRATCH (D:/asoft-android/tmp-ios16-app), SERIAL, ADB, PART_MIB.
HERE=$(cd "$(dirname "$0")" && pwd)
export PKG=com.asoft.ios.sixteen APP=files/hosted16 TMPD=/data/local/tmp/asoft-sixteenapp
export SET=${SET:-D:/watchos-hosted/image/20H392-phone}
export SCRATCH=${SCRATCH:-D:/asoft-android/tmp-ios16-app}
case "${1:-}" in
  put|status|verify|addon-in|addon-out) exec bash "$HERE/../watch/put-watch-set.sh" "$1";;
  *) sed -n '2,12p' "$0"; exit 2;;
esac
