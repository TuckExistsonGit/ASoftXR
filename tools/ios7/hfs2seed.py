#!/usr/bin/env python3
"""iOS 7 root (raw HFS+/HFSX image) -> pax tars the hosted kernel's seed unpacker takes, plus the CDHash list.

usage:
  hfs2seed.py IMG OUTDIR [--fstab FILE] [--resign]   (--resign: resign7.py, SHA-256 signatures, thin arm64)

Writes into OUTDIR:
  root.tar      every entry of the volume except what is below /private/var (the folder itself stays, empty)
  var.tar       the /private/var subtree, paths relative to it (the Data volume's seed)
  cdhashes.txt  "CDHASH HASHTYPE PATH" for every arm64 code signature (arm64 slices of Mach-O files, the arm64 dyld cache)
  stats.txt     counts, dropped entries, extended attribute names

Rules of the seed unpacker (kernel hosted patch 0004, oneios_hosted_root.c): ustar + pax headers, numeric owners, modes,
symbolic links, LIBARCHIVE.xattr.* (base64); only files, folders and links; no "..", no absolute path.
- decmpfs (com.apple.decmpfs type 3 inline / type 4 resource fork, zlib or stored) is decompressed; the attribute is dropped.
- HFS+ file hard links (type 'hlnk', creator 'hfs+') are written as copies of their iNode file (the unpacker takes no links).
- The two private metadata folders (names starting with NUL / ".HFS+ Private Directory Data") are left out.
"""
import base64
import hashlib
import io
import os
import struct
import sys
import tarfile
import zlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from hfsedit import HFS, Fork, HFS_ROOT  # noqa: E402
import resign7  # noqa: E402

S_IFMT, S_IFDIR, S_IFREG, S_IFLNK = 0o170000, 0o040000, 0o100000, 0o120000
CPU_ARM64 = 0x0100000c


def load(h):
    """parent -> list of (name, rtype, cnid, record bytes); cnid -> {xattr name: bytes}"""
    kids = {}
    for ni, ro, k, do, nd in h.leaf_records(h.catalog, h.cat_hdr):
        parent, name = h.cat_key(k)
        rtype, = struct.unpack_from('>h', nd, do)
        if rtype == 1:
            rec = nd[do:do + 88]
        elif rtype == 2:
            rec = nd[do:do + 248]
        else:
            continue
        cnid, = struct.unpack_from('>I', rec, 8)
        kids.setdefault(parent, []).append((name, rtype, cnid, rec))
    xattrs = {}
    big = []
    if h.attr_hdr:
        for ni, ro, k, do, nd in h.leaf_records(h.attributes, h.attr_hdr):
            fid, start, nlen = struct.unpack_from('>IIH', k, 4)
            name = k[14:14 + 2 * nlen].decode('utf-16-be')
            rtype, = struct.unpack_from('>I', nd, do)
            if rtype == 0x10:
                size, = struct.unpack_from('>I', nd, do + 12)
                xattrs.setdefault(fid, {})[name] = nd[do + 16:do + 16 + size]
            else:
                big.append((fid, name, rtype))
    return kids, xattrs, big


def bsd(rec):
    owner, group, admin, ownerflags, mode, special = struct.unpack_from('>IIBBHI', rec, 32)
    return owner, group, mode, special


def fork_bytes(h, raw):
    """a fork's bytes, one read per extent (hfsedit's fork_read copies block by block: quadratic on big forks)"""
    fk = Fork(raw, h.bs)
    left = fk.size
    out = bytearray()
    for start, count in fk.extents:
        if not left:
            break
        n = min(left, count * h.bs)
        h.f.seek(start * h.bs)
        got = h.f.read(n)
        if len(got) != n:
            raise ValueError('short read')
        out += got
        left -= n
    if left:
        raise ValueError('fork has more than 8 extents')
    return bytes(out)


def file_data(h, rec, xa):
    d = xa.get('com.apple.decmpfs')
    if d is None:
        return fork_bytes(h, rec[88:168])
    magic, ctype, usize = struct.unpack_from('<4sIQ', d, 0)
    assert magic == b'fpmc', magic
    body = d[16:]
    if ctype == 3:
        out = body[1:usize + 1] if body[:1] == b'\xff' else zlib.decompress(body)
    elif ctype == 4:
        rsrc = fork_bytes(h, rec[168:248])
        hdr_off, = struct.unpack_from('>I', rsrc, 0)
        base = hdr_off + 4
        count, = struct.unpack_from('<I', rsrc, base)
        parts = []
        for i in range(count):
            o, n = struct.unpack_from('<II', rsrc, base + 4 + 8 * i)
            blk = rsrc[base + o:base + o + n]
            parts.append(blk[1:] if blk[:1] == b'\xff' else zlib.decompress(blk))
        out = b''.join(parts)
    else:
        raise ValueError(f'decmpfs type {ctype}')
    if len(out) < usize:
        raise ValueError(f'decmpfs gave {len(out)} of {usize} bytes')
    return out[:usize]


def code_directories(blob):
    """(cdhash, hashtype) of every CodeDirectory in an embedded signature SuperBlob"""
    out = []
    if len(blob) < 12:
        return out
    magic, length, count = struct.unpack_from('>III', blob, 0)
    if magic != 0xfade0cc0:
        return out
    for i in range(count):
        typ, off = struct.unpack_from('>II', blob, 12 + 8 * i)
        if typ != 0 and not (0x1000 <= typ < 0x1005):
            continue
        cmagic, clen = struct.unpack_from('>II', blob, off)
        if cmagic != 0xfade0c02:
            continue
        cd = blob[off:off + clen]
        hashtype = cd[37]
        if hashtype == 1:
            digest = hashlib.sha1(cd).digest()
        elif hashtype == 2:
            digest = hashlib.sha256(cd).digest()[:20]
        elif hashtype == 3:
            digest = hashlib.sha256(cd).digest()[:20]
        elif hashtype == 4:
            digest = hashlib.sha384(cd).digest()[:20]
        else:
            continue
        out.append((digest, hashtype))
    return out


def macho_cdhashes(data):
    """CDHashes of the arm64 slice(s) of a Mach-O / fat file; [] when it is none"""
    if len(data) < 32:
        return []
    magic, = struct.unpack_from('>I', data, 0)
    slices = []
    if magic in (0xcafebabe, 0xcafebabf):
        n, = struct.unpack_from('>I', data, 4)
        if n > 32:
            return []
        for i in range(n):
            if magic == 0xcafebabe:
                cpu, sub, off, size, align = struct.unpack_from('>iiIII', data, 8 + 20 * i)
            else:
                cpu, sub, off, size, align, _ = struct.unpack_from('>iiQQII', data, 8 + 32 * i)
            if cpu & 0xffffffff == CPU_ARM64:
                slices.append(data[off:off + size])
    else:
        m, cpu = struct.unpack_from('<Ii', data, 0)
        if m == 0xfeedfacf and cpu & 0xffffffff == CPU_ARM64:
            slices.append(data)
    out = []
    for s in slices:
        m, cpu, sub, ftype, ncmds, sizeofcmds, flags, res = struct.unpack_from('<IiiIIIII', s, 0)
        at = 32
        for _ in range(ncmds):
            cmd, cmdsize = struct.unpack_from('<II', s, at)
            if cmd == 0x1d:
                dataoff, datasize = struct.unpack_from('<II', s, at + 8)
                out += code_directories(s[dataoff:dataoff + datasize])
            at += cmdsize
    return out


def cache_cdhashes(data):
    if not data.startswith(b'dyld_v1'):
        return []
    # dyld_cache_header: codeSignatureOffset/Size at 0x28/0x30 in the old layout
    off, size = struct.unpack_from('<QQ', data, 0x28)
    if off and not size:            # iOS 7's cache leaves the size 0: the signature runs to the end of the file
        size = len(data) - off
    if not off or off + size > len(data):
        return []
    return code_directories(data[off:off + size])


class Writer:
    def __init__(self, path):
        self.tar = tarfile.open(path, 'w', format=tarfile.PAX_FORMAT)
        self.entries = 0

    def add(self, name, kind, mode, uid, gid, data=b'', target='', xattrs=None):
        ti = tarfile.TarInfo(name)
        ti.uid, ti.gid = uid, gid
        ti.uname = ti.gname = ''
        ti.mode = mode & 0o7777
        ti.mtime = 1404000000
        if xattrs:
            ti.pax_headers = {'LIBARCHIVE.xattr.' + k: base64.b64encode(v).decode() for k, v in xattrs.items()}
        if kind == 'dir':
            ti.type = tarfile.DIRTYPE
            self.tar.addfile(ti)
        elif kind == 'link':
            ti.type = tarfile.SYMTYPE
            ti.linkname = target
            self.tar.addfile(ti)
        else:
            ti.type = tarfile.REGTYPE
            ti.size = len(data)
            self.tar.addfile(ti, io.BytesIO(data))
        self.entries += 1

    def close(self):
        self.tar.close()


def main():
    img, outdir = sys.argv[1], sys.argv[2]
    fstab = None
    resign = '--resign' in sys.argv
    patches = {}
    if '--patches' in sys.argv:
        import json
        patches = json.load(open(sys.argv[sys.argv.index('--patches') + 1]))['files']
    if '--fstab' in sys.argv:
        fstab = open(sys.argv[sys.argv.index('--fstab') + 1], 'rb').read()
    os.makedirs(outdir, exist_ok=True)
    h = HFS(img)
    kids, xattrs, big = load(h)
    assert not big, f'non-inline attribute records: {big[:5]}'
    # the private iNode folder (file hard links)
    inode_dir = None
    for name, rtype, cnid, rec in kids.get(HFS_ROOT, []):
        if name.startswith('\0\0\0\0HFS+ Private Data'):
            inode_dir = cnid
    inodes = {}
    if inode_dir:
        for name, rtype, cnid, rec in kids.get(inode_dir, []):
            if name.startswith('iNode'):
                inodes[int(name[5:])] = (cnid, rec)
    root_w = Writer(os.path.join(outdir, 'root.tar'))
    var_w = Writer(os.path.join(outdir, 'var.tar'))
    cd = open(os.path.join(outdir, 'cdhashes.txt'), 'w')
    stats = {'files': 0, 'dirs': 0, 'links': 0, 'hardlinks': 0, 'decmpfs': 0, 'machos': 0, 'cdhashes': 0, 'bytes': 0}
    xnames = {}
    dropped = []

    def walk(parent, path):
        for name, rtype, cnid, rec in sorted(kids.get(parent, []), key=lambda e: e[0]):
            if parent == HFS_ROOT and (name.startswith('\0') or name.startswith('.HFS+ Private Directory Data')):
                dropped.append(repr(name))
                continue
            if '/' in name or name in ('.', '..') or '\0' in name:
                dropped.append(path + '/' + repr(name))
                continue
            p = (path + '/' + name).lstrip('/')
            owner, group, mode, special = bsd(rec)
            xa = dict(xattrs.get(cnid, {}))
            if rtype == 1:
                kind = 'dir'
                data = b''
                target = ''
                stats['dirs'] += 1
            else:
                ftype, creator = rec[48:52], rec[52:56]
                if ftype == b'hlnk' and creator == b'hfs+':
                    icnid, irec = inodes[special]
                    owner, group, mode, _ = bsd(irec)
                    xa = dict(xattrs.get(icnid, {}))
                    rec = irec
                    stats['hardlinks'] += 1
                fmt = mode & S_IFMT
                if fmt == S_IFLNK:
                    kind = 'link'
                    target = fork_bytes(h, rec[88:168]).decode('utf-8')
                    data = b''
                    stats['links'] += 1
                elif fmt in (S_IFREG, 0):
                    kind = 'file'
                    target = ''
                    if 'com.apple.decmpfs' in xa:
                        stats['decmpfs'] += 1
                    data = file_data(h, rec, xa)
                    if p == 'private/etc/fstab' and fstab is not None:
                        data = fstab
                    stats['files'] += 1
                    is_cache = p.startswith('System/Library/Caches/com.apple.dyld/')
                    if patches and p in patches:
                        thin = resign7.thin_arm64(data) if not is_cache else data
                        data = resign7.apply_patches(thin, patches[p]['runs'])
                        stats['patched'] = stats.get('patched', 0) + 1
                    if resign:
                        r = resign7.resign_cache(data) if is_cache else resign7.resign_macho(data)
                        if r:
                            data, hashes = r
                            stats['resigned'] = stats.get('resigned', 0) + 1
                        else:
                            hashes = []
                    else:
                        hashes = cache_cdhashes(data) if is_cache else macho_cdhashes(data)
                    if hashes:
                        stats['machos'] += 1
                    stats['bytes'] += len(data)
                    for digest, ht in hashes:
                        cd.write(f'{digest.hex()} {ht} /{p}\n')
                        stats['cdhashes'] += 1
                else:
                    dropped.append(f'{p} (mode {mode:o})')
                    continue
            xa.pop('com.apple.decmpfs', None)
            for k in xa:
                xnames[k] = xnames.get(k, 0) + 1
            perm = mode & 0o7777 if mode else (0o755 if kind == 'dir' else 0o644)
            if p == 'private/var':
                root_w.add(p, 'dir', perm, owner, group, xattrs=xa)
                walk(cnid, '/' + p)          # its contents go to var.tar only
                continue
            if p.startswith('private/var/'):
                var_w.add(p[len('private/var/'):], kind, perm, owner, group, data, target, xa)
            else:
                root_w.add(p, kind, perm, owner, group, data, target, xa)
            if rtype == 1:
                walk(cnid, '/' + p)

    walk(HFS_ROOT, '')
    if '--slots' in sys.argv:      # files of known size and unique blocks, to be filled in place later (imgput7.py)
        root_w.add('usr/lib/asoft7', 'dir', 0o755, 0, 0)
        root_w.add('System/Library/Frameworks/OpenGLES.framework/GLEngine.bundle/GLAsoft7', 'link', 0o755, 0, 0, b'', '/usr/lib/asoft7/slot0')
        for i, mib in enumerate([48, 48, 8, 8, 8, 8, 1, 1, 1, 1]):
            body = b''.join((b'asoft7 slot %d block %8d ' % (i, b)).ljust(4096, b'.') for b in range(mib * 256))
            mine = os.path.join(os.path.dirname(outdir.rstrip('/')), 'slots', f'slot{i}')
            if os.path.exists(mine):
                fresh, hs = resign7.resign_macho(open(mine, 'rb').read())
                assert len(fresh) <= len(body)
                body = fresh + body[len(fresh):]
                cd.write(f'{hs[0][0].hex()} {hs[0][1]} /usr/lib/asoft7/slot{i}\n')
            root_w.add(f'usr/lib/asoft7/slot{i}', 'file', 0o755, 0, 0, body)
    root_w.close()
    var_w.close()
    cd.close()
    with open(os.path.join(outdir, 'stats.txt'), 'w') as f:
        f.write(f'image {img}\n')
        for k, v in stats.items():
            f.write(f'{k} {v}\n')
        f.write(f'root.tar entries {root_w.entries}\nvar.tar entries {var_w.entries}\n')
        for k, v in sorted(xnames.items()):
            f.write(f'xattr {k} {v}\n')
        for d in dropped:
            f.write(f'dropped {d}\n')
    print(open(os.path.join(outdir, 'stats.txt')).read())


if __name__ == '__main__':
    main()
