#!/usr/bin/env python3
"""Re-sign iOS 7 arm64 code with SHA-256 CodeDirectories, the way today's AMFI takes it ("Hash type is SHA1" is refused).

resign_macho(data) -> (new bytes, [(cdhash20, hashtype)]) or None when the file is not a signed arm64 Mach-O / fat file.
  - a fat file becomes its thin arm64 slice (the S25's cores run no AArch32; nothing else reads the armv7s slices)
  - the old signature is replaced at the same file offset (the end of __LINKEDIT); __LINKEDIT grows to hold the new one
  - new SuperBlob: CodeDirectory v0x20400, SHA-256, 4 KiB pages over [0, signature), the old identifier, the old flags plus
    adhoc (0x2), execSeg = __TEXT (main-binary flag for MH_EXECUTE); the old requirements and XML entitlements blobs kept,
    DER entitlements added (CoreEntitlements form) when there are XML ones; no CMS blob (the trust cache vouches)
  - special slots: requirements (2), entitlements (5), DER entitlements (7) hashed with SHA-256; Info.plist (1) and
    CodeResources (3) left zero (the kernel checks neither)
resign_cache(data) -> the same for the dyld shared cache (codeSignatureOffset kept, signature rewritten from there).
"""
import hashlib
import plistlib
import struct

CPU_ARM64 = 0x0100000c
PAGE = 4096


def _u32(b, o):
    return struct.unpack_from('>I', b, o)[0]


def apply_patches(data, runs):
    """runs = [offset, original hex, new hex, why]; every original must be there (or the new one already)"""
    out = bytearray(data)
    for off, old, new, why in runs:
        old, new = bytes.fromhex(old), bytes.fromhex(new)
        have = bytes(out[off:off + len(old)])
        if have != old and have != new:
            raise ValueError(f'patch at {off:#x} ({why}): other bytes')
        out[off:off + len(new)] = new
    return bytes(out)


def parse_superblob(blob):
    out = {}
    if len(blob) < 12 or _u32(blob, 0) != 0xfade0cc0:
        return None
    count = _u32(blob, 8)
    for i in range(count):
        typ, off = struct.unpack_from('>II', blob, 12 + 8 * i)
        length = _u32(blob, off + 4)
        out[typ] = blob[off:off + length]
    return out


# ---- DER entitlements (CoreEntitlements: APPLICATION 16 { INTEGER 1, [16] { dict } }) ----
def _dlen(n):
    if n < 0x80:
        return bytes([n])
    b = n.to_bytes((n.bit_length() + 7) // 8, 'big')
    return bytes([0x80 | len(b)]) + b


def _der(tag, body):
    return bytes([tag]) + _dlen(len(body)) + body


def _der_value(v):
    if isinstance(v, bool):
        return _der(0x01, b'\xff' if v else b'\x00')
    if isinstance(v, int):
        n = v.to_bytes(max(1, (v.bit_length() + 8) // 8), 'big', signed=True)
        return _der(0x02, n)
    if isinstance(v, str):
        return _der(0x0c, v.encode())
    if isinstance(v, (list, tuple)):
        return _der(0x30, b''.join(_der_value(x) for x in v))
    if isinstance(v, dict):
        return _der(0x31, b''.join(_der(0x30, _der(0x0c, k.encode()) + _der_value(v[k])) for k in sorted(v)))
    if isinstance(v, bytes):
        return _der(0x04, v)
    raise ValueError(f'entitlement value {type(v)}')


def der_entitlements(xml_blob):
    plist = plistlib.loads(xml_blob[8:])
    body = _der(0x70, _der(0x02, b'\x01') + _der(0xb0, _der_value(plist)))
    return struct.pack('>II', 0xfade7172, 8 + len(body)) + body


def _code_directory(code, identifier, flags, specials, exec_base, exec_limit, exec_flags):
    nspecial = max(specials) if specials else 0
    npages = (len(code) + PAGE - 1) // PAGE
    ident = identifier + b'\0'
    hdr_size = 88
    ident_off = hdr_size
    hash_off = ident_off + len(ident) + 32 * nspecial
    length = hash_off + 32 * npages
    special_hashes = b''.join(specials.get(i, b'\0' * 32) for i in range(nspecial, 0, -1))
    hdr = struct.pack('>IIIIIIIIIBBBBIIIIQQQQ', 0xfade0c02, length, 0x20400, flags, hash_off, ident_off, nspecial, npages,
                      len(code) if len(code) < 1 << 32 else 0, 32, 2, 0, 12, 0, 0, 0, 0,
                      len(code) if len(code) >= 1 << 32 else 0, exec_base, exec_limit, exec_flags)
    assert len(hdr) == hdr_size, len(hdr)
    pages = b''.join(hashlib.sha256(code[i:i + PAGE]).digest() for i in range(0, len(code), PAGE))
    return hdr + ident + special_hashes + pages


def _superblob(code, old, exec_base, exec_limit, exec_flags):
    old_cd = old[0]
    old_flags = _u32(old_cd, 12)
    ident_off = _u32(old_cd, 20)
    identifier = old_cd[ident_off:old_cd.index(b'\0', ident_off)]
    blobs = {}
    if 2 in old:
        blobs[2] = old[2]
    if 5 in old:
        blobs[5] = old[5]
        try:
            blobs[7] = der_entitlements(old[5])
        except Exception:
            pass
    specials = {slot: hashlib.sha256(b).digest() for slot, b in blobs.items()}
    cd = _code_directory(code, identifier, old_flags | 0x2, specials, exec_base, exec_limit, exec_flags)
    entries = [(0, cd)] + sorted(blobs.items())
    head = 12 + 8 * len(entries)
    index, body, at = b'', b'', head
    for typ, b in entries:
        index += struct.pack('>II', typ, at)
        body += b
        at += len(b)
    sb = struct.pack('>III', 0xfade0cc0, head + len(body), len(entries)) + index + body
    return sb, hashlib.sha256(cd).digest()[:20]


def _resign_thin(s):
    m, cpu, sub, ftype, ncmds, sizeofcmds, flags, res = struct.unpack_from('<IiiIIIII', s, 0)
    at = 32
    sig = linkedit = text = None
    for _ in range(ncmds):
        cmd, cmdsize = struct.unpack_from('<II', s, at)
        if cmd == 0x1d:
            sig = at
        elif cmd == 0x19:
            name = s[at + 8:at + 24].rstrip(b'\0')
            if name == b'__LINKEDIT':
                linkedit = at
            elif name == b'__TEXT':
                text = at
        at += cmdsize
    if sig is None or linkedit is None:
        return None
    dataoff, datasize = struct.unpack_from('<II', s, sig + 8)
    old = parse_superblob(s[dataoff:dataoff + datasize])
    if not old or 0 not in old:
        return None
    exec_base = exec_limit = 0
    if text is not None:
        exec_base, exec_limit = struct.unpack_from('<QQ', s, text + 40)   # fileoff, filesize
    out = bytearray(s[:dataoff])
    # the new size first (the load commands are inside the hashed range): build once to learn the size, then for real
    probe, _ = _superblob(bytes(out), old, exec_base, exec_limit, 1 if ftype == 2 else 0)
    newsize = (len(probe) + 15) & ~15
    struct.pack_into('<II', out, sig + 8, dataoff, newsize)
    le_vmaddr, le_vmsize, le_fileoff, le_filesize = struct.unpack_from('<QQQQ', out, linkedit + 24)
    le_filesize = dataoff + newsize - le_fileoff
    le_vmsize = max(le_vmsize, (le_filesize + 0x3fff) & ~0x3fff)
    struct.pack_into('<QQQQ', out, linkedit + 24, le_vmaddr, le_vmsize, le_fileoff, le_filesize)
    sb, cdhash = _superblob(bytes(out), old, exec_base, exec_limit, 1 if ftype == 2 else 0)
    assert len(sb) <= newsize
    return bytes(out) + sb + b'\0' * (newsize - len(sb)), [(cdhash, 2)]


def thin_arm64(data):
    if data[:4] == b'\xca\xfe\xba\xbe':
        for i in range(struct.unpack_from('>I', data, 4)[0]):
            cpu, sub, off, size, align = struct.unpack_from('>iiIII', data, 8 + 20 * i)
            if cpu & 0xffffffff == CPU_ARM64:
                return data[off:off + size]
    return data


def resign_macho(data):
    if len(data) < 32:
        return None
    magic, = struct.unpack_from('>I', data, 0)
    if magic == 0xcafebabe:
        n, = struct.unpack_from('>I', data, 4)
        if n > 32:
            return None
        for i in range(n):
            cpu, sub, off, size, align = struct.unpack_from('>iiIII', data, 8 + 20 * i)
            if cpu & 0xffffffff == CPU_ARM64:
                return _resign_thin(data[off:off + size])
        return None
    m, cpu = struct.unpack_from('<Ii', data, 0)
    if m == 0xfeedfacf and cpu & 0xffffffff == CPU_ARM64:
        return _resign_thin(data)
    return None


def resign_cache(data):
    if not data.startswith(b'dyld_v1'):
        return None
    off, = struct.unpack_from('<Q', data, 0x28)
    if not off or off >= len(data):
        return None
    old = parse_superblob(data[off:])
    if not old or 0 not in old:
        return None
    code = data[:off]
    sb, cdhash = _superblob(code, old, 0, 0, 0)
    # dyld hands F_ADDFILESIGS the size to the end of the file rounded up: end the file on a page
    pad = -(len(code) + len(sb)) % 16384
    return code + sb + b'\0' * pad, [(cdhash, 2)]
