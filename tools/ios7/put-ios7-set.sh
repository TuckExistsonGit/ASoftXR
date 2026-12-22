#!/bin/bash
# Puts the iOS 7.1.2 set (make-ios7-set.py made it) into files/hosted7 of the dev app, com.asoft.ios.dev, through run-as. It is
# tools/watch/put-watch-set.sh with iOS 7's folder, staging folder and set: the same parts, floors (2.5 GiB left on /data, 8 GB left on D:) and
# hash checks. There is no Metal add-on for iOS 7, so no addon-in.
#   SET=... SERIAL=... bash tools/ios7/put-ios7-set.sh put | status | verify
# Environment: SET (the folder, required), SERIAL, PKG (default com.asoft.ios.dev), SCRATCH (D:/asoft-android/tmp-ios7-app), ADB, PART_MIB.
HERE=$(cd "$(dirname "$0")" && pwd)
export PKG=${PKG:-com.asoft.ios.dev} APP=files/hosted7 TMPD=/data/local/tmp/asoft-ios7app
export SCRATCH=${SCRATCH:-D:/asoft-android/tmp-ios7-app}
[ -n "${SET:-}" ] || { echo "put-ios7-set: SET=folder of the set" >&2; exit 2; }
export SET
case "${1:-}" in
  put|status|verify) exec bash "$HERE/../watch/put-watch-set.sh" "$1";;
  *) sed -n '2,8p' "$0"; exit 2;;
esac
