#!/bin/bash
# Puts the iOS 16.7.16 set (make-ios16-set.sh made it) into the folder of the iOS 16 app, com.asoft.ios.sixteen, through run-as.
# It is tools/watch/put-watch-set.sh with iOS 16's package, folder, staging folder and set: the same parts, floors (2.5 GiB left on
# /data, 8 GB left on D:), hash checks and stdin from /dev/null. Commands: put, status, verify (addon-in/addon-out: there is no add-on).
#   bash tools/ios16/put-ios16-set.sh put | status | verify
# Environment: SET (default D:/watchos-hosted/image/20H392-phone), SCRATCH (D:/asoft-android/tmp-ios16-app), SERIAL, ADB, PART_MIB.
HERE=$(cd "$(dirname "$0")" && pwd)
export PKG=com.asoft.ios.sixteen APP=files/hosted16 TMPD=/data/local/tmp/asoft-sixteenapp
export SET=${SET:-D:/watchos-hosted/image/20H392-phone}
export SCRATCH=${SCRATCH:-D:/asoft-android/tmp-ios16-app}
case "${1:-}" in
  put|status|verify) exec bash "$HERE/../watch/put-watch-set.sh" "$1";;
  *) sed -n '2,9p' "$0"; exit 2;;
esac
