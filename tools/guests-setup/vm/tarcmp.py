#!/usr/bin/env python3
"""tarcmp.py A.tar B.tar: the first differing tar members (name, header fields, pax headers, content hash), at most 10 of them."""
import hashlib
import sys
import tarfile


def key(t, m):
    h = hashlib.sha256(t.extractfile(m).read()).hexdigest() if m.isreg() else None
    return (m.name, m.type, m.mode, m.uid, m.gid, m.mtime, m.size, m.linkname, sorted(m.pax_headers.items()), h)


a, b = tarfile.open(sys.argv[1]), tarfile.open(sys.argv[2])
ia, ib = iter(a), iter(b)
n = shown = 0
while True:
    x, y = next(ia, None), next(ib, None)
    if x is None and y is None:
        break
    n += 1
    if x is None or y is None:
        print('one tar is longer at member', n, (x or y).name)
        break
    kx, ky = key(a, x), key(b, y)
    if kx != ky:
        shown += 1
        print('member', n, 'differs:\n  A', kx, '\n  B', ky)
        if shown >= 10:
            break
print('compared', n, 'members,', shown, 'differences shown')
