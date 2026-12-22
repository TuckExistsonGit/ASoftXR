#!/bin/bash
# Re-signed iOS 7 root -> builder store -> set -> boot.   pipeline7.sh TAG RUN
set -euo pipefail
TAG=$1 RUN=$2
H=/mnt/d/ios7/hosted
cd /mnt/d/ios7
if [ "${SKIP_SEED:-0}" = 0 ]; then
rm -rf "$H/seed-$TAG"
python3 tools/hfs2seed.py dec/root-n51-trim.hfsx "$H/seed-$TAG" --fstab "$H/fstab.hosted" --resign --patches /mnt/d/ios7/patch/patches-11D257.json --slots | grep -v '^dropped'
cmp "$H/seed-$TAG/var.tar" "$H/var.tar" && echo "var.tar unchanged (store B still matches)"
mkdir -p "$H/trust7-$TAG"
python3 tools/mktrust7.py "$H/seed-$TAG/cdhashes.txt" "$H/trust7-$TAG/static.trustcache"
cp "$H/trust7-$TAG/static.trustcache" "$H/trust7/static.trustcache"
fi
rm -rf "/mnt/ios7-run/b$TAG" "/mnt/c/ios7-hosted/b$TAG"
WAIT=90 bash tools/builder7.sh "b$TAG" "$H/seed-$TAG/root.tar" | grep -a -v 'xnuhost I perf'
VOL=$(grep -a 'disk8s3 vol-uuid' "/mnt/ios7-run/b$TAG/xnuhost.log" | head -1 | sed 's/.*vol-uuid: \([0-9A-F-]*\).*/\1/')
echo "store volume $VOL"
rm -rf /mnt/ios7-run/set7
bash tools/mkset7.sh "/mnt/ios7-run/b$TAG/data/data.img" /mnt/ios7-run/set7 "$VOL"
rm -rf "/mnt/c/ios7-hosted/b$TAG"
rm -rf "/mnt/ios7-run/b$TAG"
TIMEOUT=${TIMEOUT:-600} bash tools/run7h.sh "$RUN"
