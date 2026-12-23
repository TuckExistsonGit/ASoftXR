#!/bin/bash
# The iOS 7.1.2 (11D257, iPhone6,1) hosted set from two builder stores:
#   os.img    = builder A's Data store (an APFS container whose volume holds the iOS 7 root tree), read-only, chunk-hashed
#   data seed = var.tar; the Data store of a run starts as a copy of builder B's store (already marked with that seed)
#   trust/static.trustcache = the iOS 7 CDHashes (SHA-1 type), no systemos/app disks (kernel 0130: root = cache volume)
#   mkset7.sh STORE_A SETDIR VOLUME_UUID   (the UUID from the builder log's handle_mount line: apfs-info cannot read a used store's block 0)
set -euo pipefail
A=$1 SET=$2 VOL=$3
T=/root/wt/ios16-image/tools/oneios-tool/target/release/oneios-tool
H=/mnt/d/ios7/hosted
mkdir -p "$SET/trust" "$SET/overlay/userland"
mv "$A" "$SET/os.img"   # the builder store is not needed again
cp "$H/var.tar" "$SET/data.seed"
cp "$H/trust7/static.trustcache" "$SET/trust/static.trustcache"
printf '# iOS 7 (iPhone 5s is @2x)\nscale=2\n' > "$SET/overlay/userland/xnuhost.conf"
"$T" image hashes "$SET/os.img" "$SET/os.img.hashes"
echo "$VOL" > "$SET/os.apfs-info.txt"
python3 -I - "$SET" <<'PY'
import hashlib, json, os, re, sys, tarfile
d = sys.argv[1]
def sha(p):
    h = hashlib.sha256(); n = 0
    with open(os.path.join(d, p), 'rb') as f:
        while True:
            b = f.read(1 << 22)
            if not b: break
            h.update(b); n += len(b)
    return n, h.hexdigest()
info = open(os.path.join(d, 'os.apfs-info.txt')).read()
uuids = re.findall(r'[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}', info)
vol = uuids[-1].upper()
files = []
for p, role, extra in [('os.img', 'os', {'format': 'apfs-raw', 'read_only': True, 'hashes': 'os.img.hashes',
                                         'apfs': {'volumes': [{'name': 'Data', 'uuid': vol}]}}),
                       ('os.img.hashes', 'hashes', {}),
                       ('data.seed', 'data-seed', {'format': 'tar', 'root': '/private/var',
                                                   'entries': sum(1 for _ in tarfile.open(os.path.join(d, 'data.seed')))}),
                       ('trust/static.trustcache', 'trust-static', {'format': 'img4-payload'}),
                       ('overlay/userland/xnuhost.conf', 'overlay', {})]:
    n, h = sha(p)
    e = {'path': p, 'size': n, 'sha256': h, 'role': role}
    e.update(extra)
    files.append(e)
m = {'format': 1, 'name': 'oneios-image', 'id': 'ios-7.1.2-11D257-iPhone6-1', 'os': 'iOS', 'version': '7.1.2',
     'build': '11D257', 'device': 'iPhone6,1', 'board': 'n51ap', 'arch': 'arm64', 'chip_id': 0x8960, 'board_id': 0,
     'chunk': 1048576,
     'data': {'seed': 'data.seed', 'volume_uuid': '00000000-0000-0000-0000-000000000000', 'volume_name': 'Data',
              'case_sensitive': True, 'store_gib': 16},
     'kernel': None, 'files': files}
json.dump(m, open(os.path.join(d, 'manifest.json'), 'w'), indent=2)
print('manifest: os volume', vol)
PY
