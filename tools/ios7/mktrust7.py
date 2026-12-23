#!/usr/bin/env python3
"""cdhashes.txt ("CDHASH HASHTYPE PATH") -> an IM4P trust cache ("trst", version 2 module) xnuhost takes as
trust/static.trustcache. Each entry keeps its own hash type (iOS 7 = 1, SHA-1); flags 0, constraint category 0.
usage: mktrust7.py cdhashes.txt OUT.trustcache
"""
import hashlib
import struct
import sys


def der_len(n):
    if n < 0x80:
        return bytes([n])
    b = n.to_bytes((n.bit_length() + 7) // 8, 'big')
    return bytes([0x80 | len(b)]) + b


def der(tag, body):
    return bytes([tag]) + der_len(len(body)) + body


entries = {}
for line in open(sys.argv[1]):
    parts = line.split(None, 2)
    if len(parts) < 2:
        continue
    entries[bytes.fromhex(parts[0])] = int(parts[1])
body = b''.join(h + struct.pack('<BBBB', t, 0, 0, 0) for h, t in sorted(entries.items()))
uuid = hashlib.sha256(body).digest()[:16]
module = struct.pack('<I', 2) + uuid + struct.pack('<I', len(entries)) + body
im4p = der(0x30, der(0x16, b'IM4P') + der(0x16, b'trst') + der(0x16, b'asoft ios7 11D257') + der(0x04, module))
open(sys.argv[2], 'wb').write(im4p)
print(f'{len(entries)} entries, module {len(module)} bytes, file {len(im4p)} bytes')
