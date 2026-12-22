#!/usr/bin/env python3
"""Writes setup/vision-rooms.json: where, inside Apple's visionOS 27.2 Simulator Runtime, the six synthetic rooms are, so that
the phone fetches only those bytes (HTTP range requests) and not the 7.65 GB archive. The recipe holds no byte of Apple's:
offsets, sizes and SHA-256 sums. Nothing is typed by hand.

  python3 -I -B gen_vision_rooms.py --asset asset.json --lzfse liblzfse.so --cache DIR --rooms-sha rooms.sha256
      [--verify ROOM,ROOM | all] [--cap BYTES] [--out FILE]

  --asset      Apple's answer about the runtime (gdmf.apple.com/v2/assets: __BaseURL, __RelativePath, _DownloadSize,
               ArchiveDecryptionKey). The key is NOT written into the recipe: the phone asks Apple for it.
  --rooms-sha  "sha256 *./Room/..." lines of the rooms' 56 files (the PC's copy): every file the recipe names must be in it
  --verify     also fetches these rooms' data and checks their SHA-256 (all: every file)
  --cap        the run stops before it fetches more than this in all (the cache counts)

The layers, outermost first, and why each can be entered in the middle:
  AEA1 (profile 1)   clusters of 256 segments of 1 MiB, every segment encrypted and LZFSE-packed (or stored) on its own
  Apple Archive      the first entry's data is a pbzx stream
  pbzx               chunks of 4 MiB, XZ or stored, each with its sizes in front; the chunk table is found by jumping over the
                     runs of stored chunks (this script; the recipe carries the chunks it needs)
  Apple Archive      one entry, the .dmg
  UDIF               chunks (LZFSE, stored, zero) with their table at the image's end
  APFS               the files' extents; a compressed file (com.apple.decmpfs) is its own LZFSE/LZVN/zlib blocks
"""
import argparse
import base64
import ctypes
import hashlib
import hmac
import json
import lzma
import os
import plistlib
import struct
import sys
import time
import urllib.request
import zlib

from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes

CH = 4 << 20
ROOMS_PATH = ('Library/Developer/CoreSimulator/Profiles/Runtimes/xrOS 27.2.simruntime/Contents/Resources/RuntimeRoot/'
              'System/Library/Assets/SystemEnvironments/SyntheticEnvironments')


def hmac256(key, data):
    return hmac.new(key, data, hashlib.sha256).digest()


def hkdf(ikm, info, n, salt=b'\0' * 32):
    prk = hmac256(salt, ikm)
    out, t, i = b'', b'', 1
    while len(out) < n:
        t = hmac256(prk, t + info + bytes([i]))
        out += t
        i += 1
    return out[:n]


def ctr(data, key, iv):
    d = Cipher(algorithms.AES(key), modes.CTR(iv)).decryptor()
    return d.update(data) + d.finalize()


def material(ikm, info):
    b = hkdf(ikm, info, 80)
    return b[:32], b[32:64], b[64:80]


class Remote:
    """Range requests, every one kept in the cache folder; the total is capped."""

    def __init__(self, url, cache, cap):
        self.url, self.cache, self.cap = url, cache, cap
        os.makedirs(cache, exist_ok=True)
        self.stat = os.path.join(cache, 'stat.json')
        self.st = json.load(open(self.stat)) if os.path.exists(self.stat) else {'bytes': 0, 'reqs': 0}

    def get(self, off, n):
        name = os.path.join(self.cache, f'r{off}_{n}')
        if os.path.exists(name):
            return open(name, 'rb').read()
        if self.st['bytes'] + n > self.cap:
            raise SystemExit(f'the cap of {self.cap} bytes would be passed ({self.st["bytes"]} fetched)')
        for i in range(8):
            try:
                rq = urllib.request.Request(self.url, headers={'Range': f'bytes={off}-{off + n - 1}', 'User-Agent': 'asoft-setup'})
                with urllib.request.urlopen(rq, timeout=90) as r:
                    b = r.read()
                    if r.status != 206 or len(b) != n:
                        raise OSError(f'status {r.status}, {len(b)} of {n}')
                break
            except OSError as e:
                print('retry', e, file=sys.stderr)
                time.sleep(1 + i)
        else:
            raise SystemExit('a request failed eight times')
        self.st['bytes'] += n
        self.st['reqs'] += 1
        with open(name, 'wb') as f:
            f.write(b)
        with open(self.stat, 'w') as f:
            json.dump(self.st, f)
        return b


class Lzfse:
    def __init__(self, lib):
        self.lz = ctypes.CDLL(lib)
        self.lz.lzfse_decode_buffer.restype = ctypes.c_size_t
        self.lz.lzfse_decode_buffer.argtypes = [ctypes.c_char_p, ctypes.c_size_t, ctypes.c_char_p, ctypes.c_size_t, ctypes.c_void_p]

    def __call__(self, src, size):
        out = ctypes.create_string_buffer(size + 1)
        r = self.lz.lzfse_decode_buffer(out, size + 1, bytes(src), len(src), None)
        if r != size:
            raise ValueError(f'LZFSE gave {r}, not {size}')
        return out.raw[:size]


class Aea:
    """The archive's plaintext, read a segment at a time."""

    def __init__(self, remote, key, lzfse):
        self.r, self.lz = remote, lzfse
        head = remote.get(0, 4096)
        magic, ps, alen = struct.unpack_from('<4sII', head, 0)
        assert magic == b'AEA1' and ps & 0xffffff == 1, 'not an AEA1 archive of profile 1'
        q = 12 + alen
        self.salt, self.profile_word = head[q:q + 32], ps
        q += 32
        root, first = head[q + 32:q + 80], head[q + 80:q + 112]
        q += 112
        self.main = hkdf(key, b'AEA_AMK' + struct.pack('<I', ps), 32, self.salt)
        _m, k, iv = material(self.main, b'AEA_RHEK')
        self.fsize, _es, self.segsz, nseg, self.comp, cks = struct.unpack_from('<QQIIBB', ctr(root, k, iv), 0)
        assert self.comp == ord('e'), 'the segments are not LZFSE'
        cksz = {0: 0, 1: 8, 2: 32}[cks]
        entry = cksz + 8
        self.nseg = nseg
        ix = os.path.join(remote.cache, 'aea-segments.json')
        if os.path.exists(ix):
            self.segs = json.load(open(ix))
        else:
            self.segs, off, out, c, mac = [], q, 0, 0, first
            while out < self.fsize:
                ck = hkdf(self.main, b'AEA_CK' + struct.pack('<I', c), 32)
                mm, mk, miv = material(ck, b'AEA_CHEK')
                ch = remote.get(off, entry * nseg + 32 + 32 * nseg)
                hd, macs = ch[:entry * nseg], ch[entry * nseg:]
                assert hmac256(mm, macs + hd + struct.pack('<Q', len(macs))) == mac, f'cluster {c} HMAC'
                mac = macs[:32]
                pl = ctr(hd, mk, miv)
                p = off + len(ch)
                for i in range(nseg):
                    d, s = struct.unpack_from('<II', pl, i * entry)
                    if d:
                        self.segs.append([p, s, d])
                        p += s
                        out += d
                off = p
                c += 1
            json.dump(self.segs, open(ix, 'w'))
        self.cache = {}
        self.touched = set()

    def segment(self, n):
        self.touched.add(n)
        if n not in self.cache:
            off, s, d = self.segs[n]
            ck = hkdf(self.main, b'AEA_CK' + struct.pack('<I', n // self.nseg), 32)
            _m, k, iv = material(ck, b'AEA_SK' + struct.pack('<I', n % self.nseg))
            pl = ctr(self.r.get(off, s), k, iv)
            if len(self.cache) > 64:
                self.cache.pop(next(iter(self.cache)))
            self.cache[n] = pl if s == d else self.lz(pl, d)
        return self.cache[n]

    def read(self, off, n):
        out = bytearray()
        while n > 0 and off < self.fsize:
            s, o = divmod(off, self.segsz)
            b = self.segment(s)
            k = min(n, len(b) - o)
            out += b[o:o + k]
            off += k
            n -= k
        return bytes(out)


class Pbzx:
    """The first entry's pbzx stream: chunk index -> (position of its header in the plaintext, stored size)."""

    def __init__(self, aea, cache):
        self.a = aea
        head = aea.read(0, 1 << 12)
        at = head.find(b'pbzx')
        dat = head.rfind(b'DATC', 0, at)
        self.length = struct.unpack_from('<Q', head, dat + 4)[0]
        assert struct.unpack_from('>Q', head, at + 4)[0] == CH
        self.end = at + self.length
        self.first = at + 12
        path = os.path.join(cache, 'chunks.json')
        # [index, position, stored size, count]: count chunks from index on, more than one only for stored chunks
        self.ix = json.load(open(path)) if os.path.exists(path) else [[0, self.first, self.header(self.first)[1], 1]]
        self.path = path
        self.xz = {}
        self.touched = set()

    def header(self, pos):
        return struct.unpack('>QQ', self.a.read(pos, 16))

    def locate(self, i):
        """(position, stored size) of chunk i; the table grows as far as it is asked."""
        while True:
            last = self.ix[-1]
            if i < last[0] + last[3]:
                break
            index, pos, c, count = last
            nxt = pos + (count - 1) * (CH + 16) + 16 + c
            j = index + count
            u, cs = self.header(nxt)
            assert nxt < self.end and u <= CH and 0 < cs <= u, (j, nxt, u, cs)
            stride = 1
            if cs == CH:
                stride = min(128, max(2, count * 2))
                while stride > 1:
                    p = nxt + (stride - 1) * (CH + 16)
                    if p + 16 <= self.end and self.header(p) == (CH, CH):
                        break
                    stride //= 2
            self.ix.append([j, nxt, cs, stride])
            json.dump(self.ix, open(self.path, 'w'))
        lo, hi = 0, len(self.ix) - 1
        while lo < hi:
            mid = (lo + hi + 1) // 2
            if self.ix[mid][0] <= i:
                lo = mid
            else:
                hi = mid - 1
        index, pos, c, _n = self.ix[lo]
        return pos + (i - index) * (CH + 16), c

    def read(self, off, n):
        """Bytes [off, off+n) of the decompressed stream."""
        out = bytearray()
        while n > 0:
            i, o = divmod(off, CH)
            pos, c = self.locate(i)
            self.touched.add(i)
            u = self.header(pos)[0]
            if c == u:
                b = self.a.read(pos + 16 + o, min(n, u - o))
            else:
                if i not in self.xz:
                    self.xz[i] = lzma.decompress(self.a.read(pos + 16, c))
                b = self.xz[i][o:o + n]
            assert b, f'the stream ends at {off}'
            out += b
            off += len(b)
            n -= len(b)
        return bytes(out)


class Dmg:
    """The UDIF image in the stream: reads of the disk it holds."""

    def __init__(self, pbzx, lzfse):
        self.p, self.lz = pbzx, lzfse
        h = pbzx.read(0, 512)
        assert h[:4] == b'AA01'
        self.base = struct.unpack_from('<H', h, 4)[0]
        at = h.find(b'DATC')
        self.length = struct.unpack_from('<Q', h, at + 4)[0]
        k = pbzx.read(self.base + self.length - 512, 512)
        assert k[:4] == b'koly', 'no UDIF trailer at the image\'s end'
        fork = struct.unpack_from('>Q', k, 24)[0]
        xo, xl = struct.unpack_from('>QQ', k, 216)
        xml = plistlib.loads(pbzx.read(self.base + xo, xl))
        self.chunks = []        # (disk offset, disk size, type, image offset, stored size)
        for blk in xml['resource-fork']['blkx']:
            d = blk['Data']
            assert d[:4] == b'mish'
            first, = struct.unpack_from('>Q', d, 8)
            data_off, = struct.unpack_from('>Q', d, 24)
            count, = struct.unpack_from('>I', d, 200)
            for i in range(count):
                t, _c, sec, secs, co, cl = struct.unpack_from('>IIQQQQ', d, 204 + 40 * i)
                if t in (0xffffffff, 0x7ffffffe):
                    continue
                self.chunks.append(((first + sec) * 512, secs * 512, t, fork + data_off + co, cl))
        self.chunks.sort()
        self.starts = [c[0] for c in self.chunks]
        self.cache = {}

    def chunk_at(self, off):
        import bisect
        k = bisect.bisect_right(self.starts, off) - 1
        while k >= 0 and self.chunks[k][1] == 0:
            k -= 1
        start, size = self.chunks[k][0], self.chunks[k][1]
        assert start <= off < start + size, f'no chunk for disk offset {off}'
        return k

    def decode(self, k):
        if k not in self.cache:
            _start, size, t, at, cl = self.chunks[k]
            if t in (0, 2):
                b = bytes(size)
            elif t == 1:
                b = self.p.read(self.base + at, size)
            elif t == 0x80000007:
                b = self.lz(self.p.read(self.base + at, cl), size)
            elif t == 0x80000005:
                b = zlib.decompress(self.p.read(self.base + at, cl))
            else:
                raise ValueError(f'UDIF chunk type {t:#x}')
            if len(self.cache) > 256:
                self.cache.pop(next(iter(self.cache)))
            self.cache[k] = b
        return self.cache[k]

    def read(self, off, n):
        out = bytearray()
        while n > 0:
            k = self.chunk_at(off)
            o = off - self.chunks[k][0]
            m = min(n, self.chunks[k][1] - o)
            out += self.decode(k)[o:o + m]
            off += m
            n -= m
        return bytes(out)


class Apfs:
    """Just enough of APFS to walk to one folder and name the extents of its files."""

    def __init__(self, dmg):
        self.d = dmg
        gpt = dmg.read(512, 512)
        assert gpt[:8] == b'EFI PART'
        lba, num, size = struct.unpack_from('<QII', gpt, 72)
        table = dmg.read(lba * 512, num * size)
        apfs = bytes.fromhex('ef5734 7c0000 aa11 aa11 00306543ecac'.replace(' ', ''))
        self.part = None
        for i in range(num):
            e = table[i * size:(i + 1) * size]
            if e[:16] == apfs:
                self.part = struct.unpack_from('<Q', e, 32)[0] * 512
        assert self.part is not None, 'no APFS partition'
        sb = dmg.read(self.part, 4096)
        assert sb[32:36] == b'NXSB'
        self.bs = struct.unpack_from('<I', sb, 36)[0]
        desc_n = struct.unpack_from('<I', sb, 104)[0] & 0x7fffffff
        desc_base = struct.unpack_from('<Q', sb, 112)[0]
        best = sb
        for i in range(desc_n):
            b = self.block(desc_base + i)
            if b[32:36] == b'NXSB' and struct.unpack_from('<Q', b, 16)[0] > struct.unpack_from('<Q', best, 16)[0]:
                best = b
        nx_omap = struct.unpack_from('<Q', best, 160)[0]
        fs_oid = struct.unpack_from('<Q', best, 184)[0]
        self.nx_omap = struct.unpack_from('<Q', self.block(nx_omap), 48)[0]
        vol = self.block(self.omap(self.nx_omap, fs_oid))
        assert vol[32:36] == b'APSB'
        vomap, root = struct.unpack_from('<QQ', vol, 128)
        self.vomap = struct.unpack_from('<Q', self.block(vomap), 48)[0]
        self.root = root
        incompat = struct.unpack_from('<Q', vol, 56)[0]
        self.hashed = bool(incompat & 0x9)      # case or normalization insensitive
        # a sealed volume: the fs tree's children are numbered from the root's own id, and the file extents are in a tree
        # of their own, made of physical blocks
        self.sealed = bool(incompat & 0x20)
        self.fext = struct.unpack_from('<Q', vol, 1032)[0] if self.sealed else 0

    def block(self, n):
        return self.d.read(self.part + n * self.bs, self.bs)

    def node(self, b):
        flags, level = struct.unpack_from('<HH', b, 32)
        n = struct.unpack_from('<I', b, 36)[0]
        toff, tlen = struct.unpack_from('<HH', b, 40)
        keys = 56 + toff + tlen
        end = len(b) - (40 if flags & 1 else 0)
        out = []
        for i in range(n):
            if flags & 4:
                ko, vo = struct.unpack_from('<HH', b, 56 + toff + 4 * i)
                kl, vl = 16, (8 if level else 16)
            else:
                ko, kl, vo, vl = struct.unpack_from('<HHHH', b, 56 + toff + 8 * i)
            out.append((b[keys + ko:keys + ko + kl], b[end - vo:end - vo + vl]))
        return level, out

    def omap(self, tree, oid):
        b = self.block(tree)
        while True:
            level, ents = self.node(b)
            best = None
            for k, v in ents:
                ko, xid = struct.unpack_from('<QQ', k)
                if ko < oid or (ko == oid):
                    best = (ko, v)
                if ko > oid:
                    break
            assert best, f'oid {oid} is not in the object map'
            if level == 0:
                assert best[0] == oid, f'oid {oid} is not in the object map'
                return struct.unpack_from('<Q', best[1], 8)[0]
            b = self.block(struct.unpack_from('<Q', best[1])[0])

    def records(self, oid, kind=None):
        """(type, key, value) of object @oid's records, in the tree's order."""
        out = []

        def key_of(k):
            x = struct.unpack_from('<Q', k)[0]
            return x & 0x0fffffffffffffff, x >> 60

        want_lo = (oid, kind if kind is not None else 0)
        want_hi = (oid, kind if kind is not None else 15)

        def walk(vid):
            level, ents = self.node(self.block(self.omap(self.vomap, vid)))
            if level == 0:
                for k, v in ents:
                    o, t = key_of(k)
                    if o == oid and (kind is None or t == kind):
                        out.append((t, k, v))
                return
            for i, (k, v) in enumerate(ents):
                if key_of(k) > want_hi:
                    break
                if i + 1 < len(ents) and key_of(ents[i + 1][0]) < want_lo:
                    continue
                walk(struct.unpack_from('<Q', v)[0] + (self.root if self.sealed else 0))

        walk(self.root)
        return out

    def listdir(self, oid):
        out = {}
        for _t, k, v in self.records(oid, 9):
            if self.hashed:
                n = struct.unpack_from('<I', k, 8)[0] & 0x3ff
                name = k[12:12 + n]
            else:
                n = struct.unpack_from('<H', k, 8)[0]
                name = k[10:10 + n]
            out[name.rstrip(b'\0').decode()] = (struct.unpack_from('<Q', v)[0], struct.unpack_from('<H', v, 16)[0] & 0xf)
        return out

    def lookup(self, path):
        oid = 2
        for part in path.split('/'):
            names = self.listdir(oid)
            assert part in names, f'{part} is not there; there is {sorted(names)[:20]}'
            oid = names[part][0]
        return oid

    def extents(self, oid, size):
        """[(disk offset or None for a hole, length)] covering @size bytes of the data stream @oid."""
        out, at = [], 0
        for logical, ln, phys in self.file_extents(oid):
            ln &= 0x00ffffffffffffff
            if logical > at:
                out.append((None, logical - at))
                at = logical
            take = min(ln, size - at)
            if take > 0:
                out.append((self.part + phys * self.bs if phys else None, take))
                at += take
        if at < size:
            out.append((None, size - at))
        return out

    def file_extents(self, oid):
        """[(logical offset, length with flags, physical block)] of the data stream @oid."""
        if not self.sealed:
            return [(struct.unpack_from('<Q', k, 8)[0], *struct.unpack_from('<QQ', v)) for _t, k, v in self.records(oid, 8)]
        out = []

        def walk(paddr):
            level, ents = self.node(self.block(paddr))
            for i, (k, v) in enumerate(ents):
                o, logical = struct.unpack_from('<QQ', k)
                if level == 0:
                    if o == oid:
                        out.append((logical, *struct.unpack_from('<QQ', v)))
                    continue
                if o > oid:
                    break
                if i + 1 < len(ents) and struct.unpack_from('<Q', ents[i + 1][0])[0] < oid:
                    continue
                walk(struct.unpack_from('<Q', v)[0])

        walk(self.fext)
        return out

    def file(self, oid):
        """What makes the file: (size, 'plain', extents) or (size, 'decmpfs', type, extents-or-inline)."""
        inode, xattrs = None, {}
        for t, k, v in self.records(oid):
            if t == 3:
                inode = v
            elif t == 4:
                n = struct.unpack_from('<H', k, 8)[0]
                xattrs[k[10:10 + n].rstrip(b'\0').decode()] = v
        private = struct.unpack_from('<Q', inode, 8)[0]
        flags = struct.unpack_from('<I', inode, 68)[0]
        if flags & 0x20:
            def stream(v):
                f, ln = struct.unpack_from('<HH', v)
                if f & 2:
                    return ('inline', v[4:4 + ln])
                sid, ssize = struct.unpack_from('<QQ', v, 4)
                return ('extents', (ssize, self.extents(sid, ssize)))
            how, data = stream(xattrs['com.apple.decmpfs'])
            assert how == 'inline', 'a decmpfs header outside its record'
            magic, ct, usize = struct.unpack_from('<4sIQ', data)
            assert magic == b'fpmc'
            if ct in (4, 8, 12, 14):
                how, rsrc = stream(xattrs['com.apple.ResourceFork'])
                assert how == 'extents'
                return usize, ct, rsrc
            return usize, ct, ('inline', data[16:])
        size = 0
        num = struct.unpack_from('<H', inode, 92)[0] if len(inode) > 96 else 0
        p = 96 + 4 * num
        for i in range(num):
            xt, _f, xs = struct.unpack_from('<BBH', inode, 96 + 4 * i)
            if xt == 8:
                size = struct.unpack_from('<Q', inode, p)[0]
            p += (xs + 7) & ~7
        return size, 0, (size, self.extents(private, size))


def read_stream(dmg, ssize, extents):
    out = bytearray()
    for off, n in extents:
        out += bytes(n) if off is None else dmg.read(off, n)
    return bytes(out[:ssize])


def resource_blocks(ct, usize, rsrc_head, rsrc_size):
    """[(offset, length) in the resource fork] of the 64 KiB blocks of an LZVN (8) or LZFSE (12) compressed file."""
    assert ct in (8, 12), f'decmpfs type {ct}'
    count = (usize + 0xffff) // 0x10000
    table = struct.unpack_from(f'<{count + 1}I', rsrc_head)
    return [(table[i], table[i + 1] - table[i]) for i in range(count)]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--asset', required=True)
    ap.add_argument('--lzfse', required=True)
    ap.add_argument('--cache', required=True)
    ap.add_argument('--rooms-sha', required=True)
    ap.add_argument('--verify', default='')
    ap.add_argument('--audience', default='02d8e57e-dd1c-4090-aa50-b4ed2aef0062',
                    help='the asset audience the phone names when it asks Apple for the archive\'s key')
    ap.add_argument('--cap', type=int, default=450_000_000)
    ap.add_argument('--out', default=os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'setup', 'vision-rooms.json'))
    a = ap.parse_args()
    asset = json.load(open(a.asset))
    url = asset['__BaseURL'] + asset['__RelativePath']
    sums = {}
    for line in open(a.rooms_sha, encoding='utf-8'):
        sha, name = line.split(None, 1)
        sums[name.strip().lstrip('*').removeprefix('./')] = sha
    lz = Lzfse(a.lzfse)
    remote = Remote(url, a.cache, a.cap)
    aea = Aea(remote, base64.b64decode(asset['ArchiveDecryptionKey']), lz)
    pbzx = Pbzx(aea, a.cache)
    dmg = Dmg(pbzx, lz)
    fs = Apfs(dmg)
    top = fs.lookup(ROOMS_PATH)

    files = []

    def walk(oid, rel):
        for name, (child, kind) in sorted(fs.listdir(oid).items()):
            if kind == 4:
                walk(child, rel + name + '/')
            else:
                assert kind == 8, f'{rel}{name} is not a file'
                files.append((rel + name, child))

    walk(top, '')
    assert sorted(f for f, _ in files) == sorted(sums), 'the runtime\'s rooms are not the files of rooms.sha256'
    print(f'{len(files)} files; fetched so far {remote.st}')

    used_chunks = []        # the UDIF chunks, in the order the recipe numbers them
    number = {}

    def pieces(extents):
        """[[chunk, offset, length]] (chunk -1: zeros) of a list of disk extents."""
        out = []
        for off, n in extents:
            if off is None:
                out.append([-1, 0, n])
                continue
            while n > 0:
                k = dmg.chunk_at(off)
                o = off - dmg.chunks[k][0]
                m = min(n, dmg.chunks[k][1] - o)
                if dmg.chunks[k][2] in (0, 2):
                    out.append([-1, 0, m])
                else:
                    if k not in number:
                        number[k] = len(used_chunks)
                        used_chunks.append(k)
                    out.append([number[k], o, m])
                off += m
                n -= m
        return out

    entries, plans = [], []
    for rel, oid in files:
        size, ct, data = fs.file(oid)
        e = {'path': rel, 'size': size, 'sha256': sums[rel]}
        if ct == 0:
            ssize, ext = data
            e['pieces'] = pieces(ext)
            plans.append((e, ('plain', ssize, ext)))
        else:
            e['decmpfs'] = ct
            if data[0] == 'inline':
                # the bytes are in the file system's own records: the phone needs the block that holds them
                raise SystemExit(f'{rel}: compressed data inline in the record (type {ct}); not handled')
            ssize, ext = data
            count = (size + 0xffff) // 0x10000
            head = read_stream(dmg, 4 * (count + 1), ext_prefix(ext, 4 * (count + 1)))
            blocks = resource_blocks(ct, size, head, ssize)
            e['pieces'] = pieces(ext)
            e['blocks'] = [[o, n] for o, n in blocks]
            plans.append((e, ('cmp', ssize, ext, ct, blocks)))
        entries.append(e)

    want = set() if not a.verify else ({f.split('/')[0] for f, _ in files} if a.verify == 'all' else set(a.verify.split(',')))
    checked = 0
    for e, plan in plans:
        if e['path'].split('/')[0] not in want:
            continue
        raw = read_stream(dmg, plan[1], plan[2])
        if plan[0] == 'cmp':
            out = bytearray()
            for i, (o, n) in enumerate(plan[4]):
                u = min(0x10000, e['size'] - 0x10000 * i)
                b = raw[o:o + n]
                if plan[3] == 12:
                    out += b[1:] if b[:1] == b'\xff' else lz(b, u)
                else:
                    out += b[1:] if b[:1] == b'\x06' else lz(b'bvxn' + struct.pack('<II', u, len(b)) + b + b'bvx$', u)
            raw = bytes(out)
        got = hashlib.sha256(raw).hexdigest()
        assert len(raw) == e['size'] and got == e['sha256'], f'{e["path"]}: {len(raw)} bytes, sha256 {got}'
        checked += 1
        print(f'ok {e["path"]} {len(raw)} {got[:12]} (fetched {remote.st["bytes"]})', flush=True)

    # what the phone fetches for these chunks: the pbzx chunks' headers are pinned, so only the segments that hold stored
    # data (or a whole XZ chunk) of the image are fetched
    chunks, pchunks, segs = [], {}, set()

    def need(pos, n):
        for s in range(pos // aea.segsz, (pos + n - 1) // aea.segsz + 1):
            segs.add(s)

    for k in used_chunks:
        _start, size, t, at, cl = dmg.chunks[k]
        stored = size if t == 1 else cl
        chunks.append([size, {1: 0, 0x80000007: 1, 0x80000005: 2}[t], dmg.base + at, stored])
        off, n = dmg.base + at, stored
        while n > 0:
            i, o = divmod(off, CH)
            pos, c = pbzx.locate(i)
            u = CH
            pchunks[i] = [pos, c, u]
            m = min(n, u - o)
            # the phone has no XZ decoder: every chunk the rooms are in must be a stored one (they are)
            assert c == u, f'the rooms are in an XZ chunk ({i})'
            need(pos + 16 + o, m)
            off += m
            n -= m
    seg_list = [[s] + aea.segs[s] for s in sorted(segs)]
    bytes_fetched = sum(s[2] for s in seg_list)
    doc = {
        'format': 1,
        'about': 'Where the six synthetic rooms of Apple\'s visionOS 27.2 Simulator Runtime are inside its archive. Written by '
                 'tools/guests-setup/gen_vision_rooms.py; offsets, sizes and SHA-256 sums only, no byte of Apple\'s.',
        'asset': {'type': asset['AssetType'], 'build': asset['Build'], 'url': url, 'bytes': asset['_DownloadSize'], 'audience': a.audience,
                  'server': 'https://gdmf.apple.com/v2/assets'},
        'aea': {'salt': aea.salt.hex(), 'profile': aea.profile_word, 'segmentBytes': aea.segsz, 'clusterSegments': aea.nseg},
        'chunkBytes': CH,
        # [index in the plaintext, offset in the .aar, stored size, plain size]
        'segments': seg_list,
        # pbzx chunk -> [index, offset of its 16-byte header in the plaintext, stored size]
        'pbzx': [[i, pchunks[i][0], pchunks[i][1]] for i in sorted(pchunks)],
        # UDIF chunks: [plain size, 0 stored / 1 LZFSE / 2 zlib, offset in the decompressed stream, stored size]
        'chunks': chunks,
        'files': entries,
        'download': {'bytes': bytes_fetched, 'requests': len(seg_list)},
        'roomsBytes': sum(e['size'] for e in entries),
    }
    with open(a.out, 'w', encoding='utf-8', newline='\n') as f:
        json.dump(doc, f, separators=(',', ':'))
        f.write('\n')
    kinds = {}
    for e in entries:
        kinds[e.get('decmpfs', 0)] = kinds.get(e.get('decmpfs', 0), 0) + 1
    print(f'{a.out}: {len(entries)} files, {doc["roomsBytes"]} bytes of rooms; the phone fetches {bytes_fetched} bytes in '
          f'{len(seg_list)} segments ({len(chunks)} disk chunks, {len(pchunks)} pbzx chunks); compression kinds {kinds}; '
          f'{checked} files checked; this run fetched {remote.st}')


def ext_prefix(extents, n):
    out = []
    for off, k in extents:
        if n <= 0:
            break
        m = min(k, n)
        out.append((off, m))
        n -= m
    return out


if __name__ == '__main__':
    main()
