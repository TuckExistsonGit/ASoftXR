# mk7.sh SETDIR : host asoft-setup from the ios7-app worktree, then the whole iOS 7 set with it
set -e
export WORK=${WORK:-/root/ios7/setup-build}
S=/mnt/d/asoft-android/wt/ios7-app/tools/setup-native/src; T=$WORK/target/release/asoft-setup
[ -x $T ] && [ -z "$(find $S -newer $T -name '*.r*')" ] || bash /mnt/d/asoft-android/wt/ios7-app/tools/build-setup-native.sh host 2>&1 | grep -E "^error|Finished|asoft-setup$" -A4 | tail -8
T=$WORK/target/release/asoft-setup
[ -x $T ] || exit 1
rm -rf "$1"; mkdir -p "$1"
$T ios7-image --root /mnt/d/ios7/dec/root-n51-trim.hfsx --patches /mnt/d/ios7/patch/patches-11D257.json --slots /mnt/d/ios7/hosted/slots --out "$1" \
  --volume-uuid 7C1E5A2B-7D34-4C0B-9B7E-1157C0DE0712 --set-id ios-7.1.2-11D257-iPhone6-1 --cdhashes /root/ios7/cur/cdhashes.txt 2>&1 | tail -4
ls -la "$1" | cut -c24-
