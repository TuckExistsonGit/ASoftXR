#!/bin/bash
# A stand-in for adb, for test-put-watch-set.sh only: the "phone" is the folder $FAKE (data/data/PKG is the app's folder,
# data/local/tmp the shell's). Understands what put-watch-set.sh sends: shell [run-as PKG sh -c '...'], push. Refuses a stdin that
# is not /dev/null. Nothing here talks to a real device.
F=${FAKE:?FAKE}
if [ "$1" = -s ]; then shift 2; fi
if read -t 1 _x; then echo "fake-adb: stdin has data" >&2; exit 90; fi
[ $? -gt 128 ] && { echo "fake-adb: stdin is not /dev/null (the read timed out)" >&2; exit 91; }
echo "$*" >> "$F/calls.log"
map() { sed "s#/data/#$F/data/#g"; }
case "$1" in
  shell)
    cmd=$2
    case "$cmd" in
      "df -k /data") echo "/dev/block/dm-7 500000000 1 ${FAKE_FREE_KB:-100000000} 1% /data";;
      "run-as "*" id") echo "uid=10123(u0_a123) gid=10123 groups=10123";;
      "run-as "*)
        pkg=$(echo "$cmd" | cut -d' ' -f2)
        inner=$(echo "$cmd" | sed "s/^run-as [^ ]* sh -c '//; s/'\$//")
        mkdir -p "$F/data/data/$pkg"; cd "$F/data/data/$pkg" || exit 1
        bash -c "$(echo "$inner" | map)";;
      *) bash -c "$(echo "$cmd" | map)";;
    esac;;
  push) dst=$(echo "$3" | map); mkdir -p "$(dirname "$dst")"; cp "$2" "$dst"; echo "1 file pushed";;
  *) echo "fake-adb: unsupported: $*" >&2; exit 92;;
esac
