#!/usr/bin/env python3
"""A check of its own of an APFS image written by ios7_apfs.rs (one checkpoint, one volume): every object's checksum and header,
every object map entry, the order and shape of every tree, directory hashes, inode counts, extents against the extent reference
tree, and the space manager's bitmaps against the blocks in use.   usage: ios7-fsck.py IMG"""
import os
import struct
import sys
import unicodedata

BS = 4096
f = open(sys.argv[1], 'rb')
size = os.fstat(f.fileno()).st_size
errors = []
used = {}


def bad(msg):
    errors.append(msg)
    if len(errors) > 40:
        report()


def report():
    for e in errors:
        print('ERROR', e)
    print(f'{len(errors)} errors')
    sys.exit(1)


def u16(d, o): return struct.unpack_from('<H', d, o)[0]
def u32(d, o): return struct.unpack_from('<I', d, o)[0]
def u64(d, o): return struct.unpack_from('<Q', d, o)[0]


def use(p, what, n=1):
    for b in range(p, p + n):
        if b in used:
            bad(f'block {b} is both {used[b]} and {what}')
        if b * BS >= size:
            bad(f'{what}: block {b} is outside the image')
        used[b] = what


def rd(p):
    f.seek(p * BS)
    d = f.read(BS)
    if len(d) != BS:
        bad(f'short read at {p}')
        report()
    return d


def cksum(d):
    a = b = 0
    for x in struct.unpack('<%dI' % ((BS - 8) // 4), d[8:]):
        a += x
        b += a
    a %= 0xffffffff
    b %= 0xffffffff
    c1 = 0xffffffff - (a + b) % 0xffffffff
    c2 = 0xffffffff - (a + c1) % 0xffffffff
    return c2 << 32 | c1


def obj(p, oid, kind, sub=0, what=''):
    d = rd(p)
    if u64(d, 0) != cksum(d):
        bad(f'{what} at {p}: checksum')
    if u64(d, 8) != oid or u64(d, 16) != 2 or u32(d, 24) != kind or u32(d, 28) != sub:
        bad(f'{what} at {p}: header oid {u64(d, 8)} xid {u64(d, 16)} type {u32(d, 24):#x}/{u32(d, 28):#x}, wanted oid {oid} type {kind:#x}/{sub:#x}')
    return d


def tree(root_oid, resolve, storage, sub, fixed, what, order):
    """(records in order, number of nodes); `resolve` gives a child's block."""
    out = []
    nodes = []

    def walk(oid, level, is_root):
        p = resolve(oid)
        use(p, what)
        d = obj(p, oid, storage | (2 if is_root else 3), sub, what)
        flags, lv, n = u16(d, 32), u16(d, 34), u32(d, 36)
        toc = 56 + u16(d, 40)
        keys = toc + u16(d, 42)
        vend = BS - (40 if is_root else 0)
        nodes.append(p)
        if level is not None and lv != level:
            bad(f'{what} at {p}: level {lv}, wanted {level}')
        want = (1 if is_root else 0) | (2 if lv == 0 else 0) | (4 if fixed else 0)
        if flags != want:
            bad(f'{what} at {p}: flags {flags}, wanted {want}')
        if n == 0 and not (is_root and lv == 0):
            bad(f'{what} at {p}: empty node')
        if n * (4 if fixed else 8) > u16(d, 42):
            bad(f'{what} at {p}: table of contents too small')
        kend, vlow, first = 0, 0, None
        for i in range(n):
            if fixed:
                k, v = u16(d, toc + 4 * i), u16(d, toc + 4 * i + 2)
                kl, vl = fixed[0], fixed[1] if lv == 0 else 8
            else:
                k, kl, v, vl = struct.unpack_from('<HHHH', d, toc + 8 * i)
            key = d[keys + k:keys + k + kl]
            val = d[vend - v:vend - v + vl]
            kend = max(kend, k + kl)
            vlow = max(vlow, v)
            if i == 0:
                first = key
            if lv:
                before = len(out)
                child = walk(u64(val, 0), lv - 1, False)
                if child != key:
                    bad(f'{what} at {p}: index key {i} is not the child\'s first key')
                if before == len(out):
                    bad(f'{what}: an empty child')
            else:
                out.append((key, val))
        free_off, free_len = u16(d, 44), u16(d, 46)
        if free_off != kend or keys + free_off + free_len != vend - vlow:
            bad(f'{what} at {p}: free space {free_off},{free_len} does not fit keys end {kend} and values {vlow}')
        if u16(d, 48) != 0xffff or u16(d, 52) != 0xffff:
            bad(f'{what} at {p}: free lists')
        return first

    walk(root_oid, None, True)
    d = rd(resolve(root_oid))
    info = d[-40:]
    if u32(info, 4) != BS:
        bad(f'{what}: node size in info')
    if u64(info, 24) != len(out):
        bad(f'{what}: key count {u64(info, 24)}, found {len(out)}')
    if u64(info, 32) != len(nodes):
        bad(f'{what}: node count {u64(info, 32)}, found {len(nodes)}')
    if out:
        lk, lval = max(len(k) for k, v in out), max(len(v) for k, v in out)
        if u32(info, 16) < lk or u32(info, 20) < lval:
            bad(f'{what}: longest key/value in info')
    ks = [order(k) for k, v in out]
    for a, b in zip(ks, ks[1:]):
        if not a < b:
            bad(f'{what}: keys out of order: {a} {b}')
    return out, len(nodes)


def omap(at, flags, what):
    use(at, what)
    d = obj(at, at, 0x4000000b, 0, what)
    if (u32(d, 32), u32(d, 36), u32(d, 40), u64(d, 56)) != (flags, 0, 0x40000002, 0):
        bad(f'{what}: fields')
    recs, n = tree(u64(d, 48), lambda p: p, 0x40000000, 0xb, (16, 16), what + ' tree', lambda k: struct.unpack('<QQ', k))
    m = {}
    for k, v in recs:
        oid, xid = struct.unpack('<QQ', k)
        fl, sz, paddr = struct.unpack('<IIQ', v)
        if xid != 2 or fl or sz != BS or oid in m:
            bad(f'{what}: entry {oid}')
        m[oid] = paddr
    return m, n + 1


nx = obj(0, 1, 0x80000001, 0, 'block 0')
use(0, 'block 0')
total = u64(nx, 40)
if nx[32:36] != b'NXSB' or u32(nx, 36) != BS or total * BS != size:
    bad('block 0: magic, block size or block count')
desc_n, data_n, desc, data = u32(nx, 104), u32(nx, 108), u64(nx, 112), u64(nx, 120)
use(desc, 'checkpoint descriptors', desc_n)
use(data, 'checkpoint data', data_n)
if rd(desc + u32(nx, 136) + u32(nx, 140) - 1) != nx:
    bad('the latest checkpoint superblock is not block 0')
cpm = obj(desc + u32(nx, 136), desc + u32(nx, 136), 0x4000000c, 0, 'checkpoint map')
eph = {}
for i in range(u32(cpm, 36)):
    kind, sub, sz, _, fs, oid, paddr = struct.unpack_from('<IIIIQQQ', cpm, 40 + 40 * i)
    eph[oid] = obj(paddr, oid, kind, sub, 'ephemeral object')
    if not data <= paddr < data + data_n:
        bad('an ephemeral object outside the data area')
next_oid = u64(nx, 88)

sm = eph[u64(nx, 152)]
if u64(nx, 168) not in eph:
    bad('no reaper')
cm, _ = omap(u64(nx, 160), 1, 'container object map')
vol_oid = u64(nx, 184)
vsb_at = cm[vol_oid]
use(vsb_at, 'volume superblock')
v = obj(vsb_at, vol_oid, 0xd, 0, 'volume superblock')
if v[32:36] != b'APSB' or u64(v, 56) != 8 or u64(v, 264) != 1:
    bad('volume superblock: magic, incompatible features or flags')
vm, omap_nodes = omap(u64(v, 128), 0, 'volume object map')


def fs_order(k):
    h = u64(k, 0)
    oid, t = h & (1 << 60) - 1, h >> 60
    if t == 9:
        return (oid, t, u32(k, 8), k[12:])
    if t == 4:
        return (oid, t, 0, k[10:])
    if t == 8:
        return (oid, t, u64(k, 8), b'')
    return (oid, t, 0, b'')


fs, fs_nodes = tree(u64(v, 136), lambda o: vm[o], 0, 0xe, None, 'file system tree', fs_order)
if len(vm) != fs_nodes:
    bad(f'{len(vm)} mappings, {fs_nodes} tree nodes')
if any(o >= next_oid for o in vm):
    bad('an object id at or above nx_next_oid')


def crc32c(data):
    c = 0xffffffff
    for b in data:
        c ^= b
        for _ in range(8):
            c = c >> 1 ^ (0x82f63b78 if c & 1 else 0)
    return c


inodes, drecs, dstreams, extents, xattrs = {}, [], {}, {}, []
for k, val in fs:
    oid, t, *_ = fs_order(k)
    if t == 3:
        inodes[oid] = val
    elif t == 9:
        x = u32(k, 8)
        name = k[12:-1]
        if (x & 0x3ff) != len(name) + 1 or k[-1]:
            bad(f'directory record of {oid}: name length')
        nfd = unicodedata.normalize('NFD', name.decode())
        if x >> 10 != crc32c(b''.join(struct.pack('<I', ord(c)) for c in nfd)) & 0x3fffff:
            bad(f'directory record of {oid}: hash of {name}')
        drecs.append((oid, name, u64(val, 0), u16(val, 16)))
    elif t == 6:
        dstreams[oid] = u32(val, 0)
    elif t == 8:
        extents.setdefault(oid, []).append((u64(k, 8), u64(val, 0), u64(val, 8)))
    elif t == 4:
        xattrs.append((oid, k[10:-1], val))
    else:
        bad(f'a record of type {t}')

children = {}
for parent, name, child, dt in drecs:
    children[parent] = children.get(parent, 0) + 1
    if parent == 1:
        continue
    if parent not in inodes or child not in inodes:
        bad(f'{name}: record of a missing inode')
        continue
    c = inodes[child]
    if u64(c, 0) != parent:
        bad(f'{name}: parent id')
    mode = u16(c, 80)
    if {0o040000: 4, 0o100000: 8, 0o120000: 10}.get(mode & 0o170000) != dt:
        bad(f'{name}: type in the record')
    if u16(inodes[parent], 80) & 0o170000 != 0o040000:
        bad(f'{name}: its parent is no folder')

nfiles = ndirs = nlinks = 0
data_blocks = 0
streams = {}
for oid, val in inodes.items():
    mode = u16(val, 80)
    kind = mode & 0o170000
    want = children.get(oid, 0) if kind == 0o040000 else 1
    if u32(val, 56) != want:
        bad(f'inode {oid}: {u32(val, 56)} children/links, found {want}')
    if oid >= 16:
        nfiles += kind == 0o100000
        ndirs += kind == 0o040000
        nlinks += kind == 0o120000
        if oid >= u64(v, 176):
            bad(f'inode {oid} at or above next_obj_id')
    num, usedx = struct.unpack_from('<HH', val, 92)
    at = 96 + 4 * num
    for i in range(num):
        t, fl, sz = struct.unpack_from('<BBH', val, 96 + 4 * i)
        if t == 8:
            streams[oid] = (u64(val, at), u64(val, at + 8))
        at += (sz + 7) & ~7
    if at != len(val) or usedx != at - 96 - 4 * num:
        bad(f'inode {oid}: extended fields')
for oid, name, val in xattrs:
    flags = u16(val, 0)
    if flags & 1:
        streams[u64(val, 4)] = (u64(val, 12), u64(val, 20))
    elif u16(val, 2) != len(val) - 4 or not flags & 2:
        bad(f'attribute {name} of {oid}: length or flags')
    if name == b'com.apple.fs.symlink' and (flags != 6 or u16(inodes[oid], 80) & 0o170000 != 0o120000):
        bad(f'link target of {oid}')
for oid, (sz, alloced) in streams.items():
    ex = sorted(extents.pop(oid, []))
    if dstreams.pop(oid, None) != 1:
        bad(f'stream {oid}: no dstream id record')
    pos = 0
    for logical, ln, phys in ex:
        if logical != pos or ln % BS:
            bad(f'stream {oid}: extents')
        pos += ln
        use(phys, f'data of {oid}', ln // BS)
        data_blocks += ln // BS
    if pos != alloced or not alloced - BS < sz <= alloced:
        bad(f'stream {oid}: size {sz}, allocated {alloced}, extents {pos}')
if extents or dstreams:
    bad(f'extents or dstream ids without a stream: {list(extents)[:5]} {list(dstreams)[:5]}')

refs, ref_nodes = tree(u64(v, 144), lambda p: p, 0x40000000, 0xf, None, 'extent reference tree', lambda k: u64(k, 0))
phys = {}
for oid in streams:
    pass
for k, val in refs:
    h = u64(k, 0)
    ln, owner, cnt = struct.unpack('<QQI', val)
    if h >> 60 != 2 or ln >> 60 != 1 or cnt != 1:
        bad('extent reference: kind or count')
    b, n = h & (1 << 60) - 1, ln & (1 << 60) - 1
    if any(used.get(x) != f'data of {owner}' for x in range(b, b + n)):
        bad(f'extent reference at {b}: not the data of {owner}')
    phys[b] = n
if sum(phys.values()) != data_blocks:
    bad('extent references do not cover the data')
snap, snap_nodes = tree(u64(v, 152), lambda p: p, 0x40000000, 0x10, None, 'snapshot metadata tree', lambda k: u64(k, 0))
if snap:
    bad('snapshot records')
got = (u64(v, 184), u64(v, 192), u64(v, 200))
if got != (nfiles, ndirs, nlinks):
    bad(f'volume counts {got}, found {(nfiles, ndirs, nlinks)}')
alloc = data_blocks + fs_nodes + omap_nodes + ref_nodes + snap_nodes
if u64(v, 88) != alloc or u64(v, 224) - u64(v, 232) != data_blocks:
    bad(f'volume allocation count {u64(v, 88)}/{u64(v, 224)}, found {alloc}/{data_blocks}')

# the space manager
bpc, cpc = u32(sm, 36), u32(sm, 40)
if (u32(sm, 32), bpc, cpc) != (BS, 32768, 126):
    bad('space manager: sizes')
blocks, chunks, ncib, ncab, free, addr = struct.unpack_from('<QQIIQI', sm, 48)
if blocks != total or chunks != -(-total // bpc) or ncib != -(-chunks // cpc) or ncab:
    bad('space manager: counts')
ip_n, ip_bm_base, ip_base = u64(sm, 152), u64(sm, 168), u64(sm, 176)
if ip_n != 3 * (chunks + ncib):
    bad('space manager: internal pool size')
use(ip_bm_base, 'internal pool bitmaps', u32(sm, 164))
use(ip_base, 'internal pool', ip_n)


def bits(p):
    return int.from_bytes(rd(p), 'little')


ip_used = set()
alloc_bits = {}
for c in range(ncib):
    at = u64(sm, addr + 8 * c)
    cib = obj(at, at, 0x40000007, 0, 'chunk info block')
    ip_used.add(at)
    if u32(cib, 32) != c or u32(cib, 36) != min(cpc, chunks - c * cpc):
        bad('chunk info block: index or count')
    for i in range(u32(cib, 36)):
        xid, start, count, nfree, bm = struct.unpack_from('<QQIIQ', cib, 40 + 32 * i)
        chunk = c * cpc + i
        if start != chunk * bpc or count != min(bpc, total - start) or xid != 2:
            bad(f'chunk {chunk}: place')
        word = 0
        if bm:
            ip_used.add(bm)
            word = bits(bm)
        if word >> count:
            bad(f'chunk {chunk}: bits past its end')
        if count - bin(word).count('1') != nfree:
            bad(f'chunk {chunk}: free count')
        alloc_bits[chunk] = word
want = {}
for b in used:
    want[b // bpc] = want.get(b // bpc, 0) | 1 << b % bpc
for chunk, word in alloc_bits.items():
    w = want.get(chunk, 0)
    if word != w:
        missing = w & ~word
        extra = word & ~w
        bad(f'chunk {chunk}: {bin(missing).count("1")} blocks in use are free in the bitmap, {bin(extra).count("1")} marked and unused')
if free != total - len(used):
    bad(f'free count {free}, found {total - len(used)}')
ipbm = bits(ip_bm_base + u16(sm, u32(sm, 328)))
if ipbm != sum(1 << (p - ip_base) for p in ip_used):
    bad('internal pool bitmap')
for q, at in ((0, 200), (1, 240)):
    oid = u64(sm, at + 8)
    d = eph.get(oid)
    if u64(sm, at) or d is None or u32(d, 36) or u64(d, BS - 16):
        bad(f'free queue {q}: not an empty tree')

if errors:
    report()
print(f'{sys.argv[1]}: clean: {total} blocks, {len(used)} in use, {nfiles} files, {ndirs} folders, {nlinks} links, '
      f'{fs_nodes} fs tree nodes, {len(vm)} object map entries, {len(refs)} extents, {data_blocks} data blocks')
