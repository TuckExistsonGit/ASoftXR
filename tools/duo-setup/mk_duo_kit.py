#!/usr/bin/env python3
"""The iPhone Duo's kernel kit (iOS 27.3, 24C69) from its parts: a deterministic ustar in gzip. Runs on the PC (WSL).

  python3 -I mk_duo_kit.py --kernel XNU.MACHO --prelink TREE --fileset DIR --tables DIR --addon FILE --cdhashes FILE --out DIR

--prelink   a UniXNU/OneiOS kernel tree with kernel/prelink/*-24C69*.json and the profile ios-27.3-24C69
--fileset   the folder with fileset_match.py, fileset_shape.py, kc_image.py and fixtures/
--tables    a folder with cache-x1.dpcm, cache.x1islands and kernel.kc.cachetab, made from the set's systemos.img
--addon     the Metal add-on WITHOUT xpc/ (refused with it: xpc/launchd.plist is Apple's file with 29 jobs changed; the phone
            makes it from its own copy of the OS image)

duo.conf and the job list come from this repository (setup/phone/duo). Nothing of Apple's goes into the kit; the tables hold hashes,
offsets and the cache's uuid. Prints every file's pin and the kit's.
"""
import argparse
import gzip
import hashlib
import io
import json
import os
import struct
import sys
import tarfile

HERE = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
NAME = 'hostedduo-kernel-kit-24C69-TESTONLY.tar.gz'
EPOCH = 1790621655


def data(path):
    with open(path, 'rb') as f:
        return f.read()


def addon_names(blob):
    if blob[:8] != b'NGPUADD2':
        sys.exit('the add-on is not an NGPUADD2 file')
    count, _, total = struct.unpack_from('<IIQ', blob, 8)
    if total != len(blob):
        sys.exit('the add-on says %d bytes and has %d' % (total, len(blob)))
    at, names = 24, []
    for _ in range(count):
        n, _, _, packed = struct.unpack_from('<IIQQ', blob, at)
        names.append(blob[at + 24:at + 24 + n - 1].decode())
        at += 24 + ((n + 7) & ~7) + ((packed + 7) & ~7)
    return names


def main():
    p = argparse.ArgumentParser()
    for k in ('kernel', 'prelink', 'fileset', 'tables', 'addon', 'cdhashes', 'out'):
        p.add_argument('--' + k, required=True)
    a = p.parse_args()
    files = {'kernel/xnu.macho': data(a.kernel)}
    for n in ('kernel/prelink/pairs-24C69.json', 'kernel/prelink/stubs-24C69.json', 'kernel/prelink/reviewed-24C69-v54.json',
              'kernel/prelink/lead/reviewed-lead-24C69-v54.json', 'kernel/prelink/user/reviewed-user-24C69-v54.json',
              'kernel/unixnu/profiles/os/ios-27.3-24C69/profile.toml'):
        files['oneios/' + n] = data(os.path.join(a.prelink, n))
    for n in ('fileset_match.py', 'fileset_shape.py', 'kc_image.py', 'fixtures/fileset-23F84-symbols.json', 'fixtures/fileset-24A446-symbols.json'):
        files['oneios/external/XnuPrelink/' + n] = data(os.path.join(a.fileset, n))
    for n in ('cache-x1.dpcm', 'cache.x1islands', 'kernel.kc.cachetab'):
        files['device/' + n] = data(os.path.join(a.tables, n))
    for n in ('duo.conf', 'on-demand-24A446.txt'):
        files['device/' + n] = data(os.path.join(HERE, 'setup', 'phone', 'duo', n)).replace(b'\r\n', b'\n')
    addon = data(a.addon)
    apple = [n for n in addon_names(addon) if n.startswith('xpc/')]
    if apple:
        sys.exit('the add-on holds ' + ', '.join(apple) + ': give the one without it')
    files['device/kernel.kc.gpuaddon'] = addon
    files['device/kernel.kc.gpuaddon.cdhashes'] = data(a.cdhashes)

    raw = io.BytesIO()
    with tarfile.open(fileobj=raw, mode='w', format=tarfile.USTAR_FORMAT) as t:
        for n in sorted(files):
            i = tarfile.TarInfo(n)
            i.size, i.mode, i.mtime = len(files[n]), 0o644, EPOCH
            t.addfile(i, io.BytesIO(files[n]))
    z = io.BytesIO()
    with gzip.GzipFile(filename='', mode='wb', compresslevel=9, fileobj=z, mtime=0) as g:
        g.write(raw.getvalue())
    kit = z.getvalue()
    os.makedirs(a.out, exist_ok=True)
    with open(os.path.join(a.out, NAME), 'wb') as f:
        f.write(kit)
    pins = {'name': NAME, 'size': len(kit), 'sha256': hashlib.sha256(kit).hexdigest(),
            'files': [{'path': n, 'size': len(files[n]), 'sha256': hashlib.sha256(files[n]).hexdigest()} for n in sorted(files)]}
    with open(os.path.join(a.out, 'kit-pins.json'), 'w') as f:
        json.dump(pins, f, indent=1)
        f.write('\n')
    for f in pins['files']:
        print(f['sha256'], '%9d' % f['size'], f['path'])
    print(pins['sha256'], '%9d' % pins['size'], NAME)


main()
