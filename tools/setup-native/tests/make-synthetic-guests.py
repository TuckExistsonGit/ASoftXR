#!/usr/bin/env python3
"""Synthetic volumes for compare-guests.sh: an iOS 16 OS volume + SystemOS volume, a watchOS OS volume, their Data copies, a device tree.
  python3 -I make-synthetic-guests.py OUTDIR"""
import os
import plistlib
import struct
import sys

out = sys.argv[1]


def mk(path, data=b'', mode=0o644):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'wb') as f:
        f.write(data)
    os.chmod(path, mode)


def sv(root, name, version, build):
    mk(os.path.join(root, 'System/Library/CoreServices/SystemVersion.plist'),
       plistlib.dumps({'ProductBuildVersion': build, 'ProductName': name, 'ProductVersion': version}, fmt=plistlib.FMT_XML))


def data_dir(d, extra):
    for n in ('mobile', 'root', 'tmp', 'db', 'run', 'log'):
        os.makedirs(os.path.join(d, n), exist_ok=True)
    extra(d)


sv(os.path.join(out, 'ios16/root'), 'iPhone OS', '16.7.16', '20H392')
for n in ('dyld_shared_cache_arm64e', 'dyld_shared_cache_arm64e.01', 'dyld_shared_cache_arm64e.map', 'other'):
    mk(os.path.join(out, 'ios16/sys/System/Library/Caches/com.apple.dyld', n), b'x')
sv(os.path.join(out, 'watch/root'), 'Watch OS', '27.2', '24S118')
mk(os.path.join(out, 'watch/root/System/Library/Caches/com.apple.dyld/dyld_shared_cache_arm64e'), b'cache')


def x16(d):
    p = os.path.join(d, 'mobile/Library/Preferences')
    os.makedirs(p)
    with open(os.path.join(p, 'com.apple.springboard.plist'), 'wb') as f:
        f.write(plistlib.dumps({'BKNoWatchdogs': False, 'keep': [1, 2, {'a': 3.5}]}, fmt=plistlib.FMT_BINARY))
    with open(os.path.join(p, 'com.apple.purplebuddy.plist'), 'wb') as f:
        f.write(plistlib.dumps({'SetupDone': False}, fmt=plistlib.FMT_XML))
    c = os.path.join(d, 'mobile/Library/UserConfigurationProfiles')
    os.makedirs(c)
    with open(os.path.join(c, 'UserSettings.plist'), 'wb') as f:
        f.write(plistlib.dumps({'restrictedValue': {'maxInactivity': {'value': 30, 'x': True}, 'o': 1}, 'z': 'k'}, fmt=plistlib.FMT_BINARY))
    os.makedirs(os.path.join(d, 'db/diagnostics'))


def xw(d):
    p = os.path.join(d, 'mobile/Library/Preferences')
    os.makedirs(p)
    with open(os.path.join(p, 'com.apple.nanobuddy.plist'), 'wb') as f:
        f.write(plistlib.dumps({'ForceNoBuddy': False, 'Extra': 'x'}, fmt=plistlib.FMT_BINARY))
    os.makedirs(os.path.join(d, 'mobile/Library/Caches/MappedImageCache'))


data_dir(os.path.join(out, 'ios16/data'), x16)
data_dir(os.path.join(out, 'watch/data'), xw)


def prop(name, val, flag=0):
    return name.encode().ljust(32, b'\0') + struct.pack('<I', len(val) | (flag << 31)) + val + b'\0' * (-len(val) % 4)


def node(props, kids):
    return struct.pack('<II', len(props), len(kids)) + b''.join(prop(*p) for p in props) + b''.join(kids)


audio = node([('name', b'audio\0'), ('acoustic-id', b'\x01\0\0\0'), ('serial-number', b'S\0')], [])
product = node([('name', b'product\0'), ('artwork-scale-factor', struct.pack('<I', 2)), ('mac-address', b'\0' * 6), ('ECID-x', b'\1\1'),
                ('placeholder', b'syscfg/SrNm/0x20,zeroes/0x20\0', 1), ('keep-me', b'abc\0')], [audio])
bb = node([('name', b'baseband\0'), ('compatible', b'baseband,n41\0'), ('imei', b'123\0')], [])
cpus = node([('name', b'cpus\0')], [])
root = node([('name', b'device-tree\0'), ('model', b'Watch7,3\0'), ('target-type', b'N207\0'), ('compatible', b'N207sAP\0Watch7,3\0AppleARM\0'),
             ('#address-cells', struct.pack('<I', 2)), ('serial-number', b'ZZZ\0')], [cpus, product, bb])
with open(os.path.join(out, 'devicetree.bin'), 'wb') as f:
    f.write(root)
