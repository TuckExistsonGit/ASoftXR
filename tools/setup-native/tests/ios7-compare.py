#!/usr/bin/env python3
"""A set of ios7-image against what the Python tools made of the same root (hfs2seed.py's root.tar, var.tar, cdhashes.txt,
mktrust7.py's trust cache): the volume mounted read-only with apfs-fuse, every path, type, mode, owner, group, size, link target,
content hash and attribute; data.seed byte for byte; the CDHash list and the trust cache.
usage: ios7-compare.py SEEDDIR SETDIR MOUNTPOINT [CDHASHES_OF_THE_SET] [PYTHON_TRUSTCACHE]     (as root: apfs-fuse)"""
import base64
import hashlib
import os
import stat
import subprocess
import sys
import tarfile

seed, out, mnt = sys.argv[1:4]
errors = []


def digest(f):
    h = hashlib.sha256()
    while True:
        b = f.read(1 << 22)
        if not b:
            return h.hexdigest()
        h.update(b)


want = {}
with tarfile.open(os.path.join(seed, 'root.tar')) as t:
    for m in t:
        x = {k[len('LIBARCHIVE.xattr.'):]: base64.b64decode(v) for k, v in m.pax_headers.items() if k.startswith('LIBARCHIVE.xattr.')}
        kind = 'd' if m.isdir() else 'l' if m.issym() else 'f'
        want[m.name.rstrip('/')] = (kind, m.mode, m.uid, m.gid, m.size if kind == 'f' else 0,
                                    m.linkname if kind == 'l' else digest(t.extractfile(m)) if kind == 'f' else '', x)
os.makedirs(mnt, exist_ok=True)
subprocess.run(['apfs-fuse', '-o', 'allow_other', os.path.join(out, 'os.img'), mnt], check=True)
have = {}
try:
    top = os.path.join(mnt, 'root') if os.path.isdir(os.path.join(mnt, 'root', 'usr')) else mnt
    for d, dirs, files in os.walk(top, onerror=lambda e: errors.append(str(e))):
        for n in dirs + files:
            p = os.path.join(d, n)
            s = os.lstat(p)
            kind = 'd' if stat.S_ISDIR(s.st_mode) else 'l' if stat.S_ISLNK(s.st_mode) else 'f' if stat.S_ISREG(s.st_mode) else '?'
            content = ''
            if kind == 'l':
                content = os.readlink(p)
            elif kind == 'f':
                with open(p, 'rb') as f:
                    content = digest(f)
            x = {}
            for name in os.listxattr(p, follow_symlinks=False):
                real = name[len('user.'):] if name.startswith('user.') else name
                if real != 'com.apple.fs.symlink':
                    x[real] = os.getxattr(p, name, follow_symlinks=False)
            have[os.path.relpath(p, top)] = (kind, stat.S_IMODE(s.st_mode), s.st_uid, s.st_gid, s.st_size if kind == 'f' else 0, content, x)
finally:
    subprocess.run(['umount', mnt], check=False)

names = ('type', 'mode', 'uid', 'gid', 'size', 'content or target', 'attributes')
for p in sorted(set(want) | set(have)):
    if p not in have:
        errors.append(f'missing in the volume: {p}')
    elif p not in want:
        errors.append(f'only in the volume: {p}')
    else:
        a, b = want[p], have[p]
        for i, n in enumerate(names):
            # apfs-fuse gives a link no permissions of its own to compare
            if a[i] != b[i] and not (n == 'mode' and a[0] == 'l'):
                errors.append(f'{p}: {n}: {str(a[i])[:80]} in root.tar, {str(b[i])[:80]} in the volume')
print(f'volume against root.tar: {len(want)} entries, {len(have)} in the volume, '
      f'{sum(1 for v in want.values() if v[0] == "f")} files, {sum(v[4] for v in want.values())} bytes, {len(errors)} differences')


def same(a, b, what):
    with open(a, 'rb') as x, open(b, 'rb') as y:
        ok = digest(x) == digest(y)
    print(f'{what}: {"the same bytes" if ok else "DIFFERENT"}')
    if not ok:
        errors.append(what)


same(os.path.join(seed, 'var.tar'), os.path.join(out, 'data.seed'), 'data.seed against var.tar')
if len(sys.argv) > 4:
    same(os.path.join(seed, 'cdhashes.txt'), sys.argv[4], 'the CDHash list against cdhashes.txt')
if len(sys.argv) > 5:
    same(sys.argv[5], os.path.join(out, 'trust/static.trustcache'), 'the trust cache against mktrust7.py\'s')
for e in errors[:40]:
    print('DIFF', e)
sys.exit(1 if errors else 0)
