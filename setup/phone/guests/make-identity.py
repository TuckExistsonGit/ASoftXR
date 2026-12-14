#!/usr/bin/env python3
"""identity.adt for xnuhost, made from a device's DeviceTree IM4P (the IPSW's Firmware/all_flash/DeviceTree.<board>.im4p).

    make-identity.py DeviceTree.n207sap.im4p identity.adt [--tool oneios-tool] [--dump]
    make-identity.py --parse identity.adt        # re-read a made file with the same checks (exit 1 when it fails)

What xnuhost reads of an identity tree (runtime/loader/src/machine.c, xl_machine_tree; main.c passes the file as
--identity or <image>/identity.adt): only
  root   model, target-type, and the first entry of compatible (the board name: MobileGestalt's hardware model);
         the tree must have /product, model and target-type or the boot stops ("the identity tree has no model...")
  /product            every property but name, AAPL,phandle, exclaves-enabled, has-exclaves, artwork-display-gamut
                      (graphics-featureset-fallbacks is trimmed there); /product/audio acoustic-id
  /baseband           (only with baseband=sim|auto) the properties that name no other node
Nothing else of the tree is used, so this tool writes only those nodes: root with model, target-type, compatible,
#address-cells, #size-cells, /product with its audio child, and /baseband when the source has one.
The whole tree once stalled the root mount of a guest on a phone (main.c ~709): that was the earlier loader that took the
tree's own arm-io, chosen, cpus and disk nodes, which describe Apple's SoC and not the virtual machine. This file has none
of them, so it cannot bring that back; that it boots has to be checked by a run.

No serial number, ECID or address is in the output: properties of the source that iBoot fills at boot are flagged
placeholders ("syscfg/SrNm/0x20,zeroes/0x20", "macaddr/wifiaddr,..."); they are dropped, and so are the properties whose
names are known to carry a device's own value. xnuhost makes the serial, chip ID and MACs of the guest itself.
"""
import os
import struct
import subprocess
import sys
import tempfile

SCRUB = ('serial-number', 'mlb-serial-number', 'unique-chip-id', 'unique-device-id', 'ecid', 'imei', 'meid', 'udid',
         'mac-address', 'wifi-address', 'bluetooth-address', 'ethernet-address', 'boot-nonce', 'random-seed', 'die-id')
PRODUCT_CHILDREN = ('audio',)


def parse(d, o=0, depth=0):
    if depth > 64:
        raise ValueError('tree too deep')
    nprops, nchildren = struct.unpack_from('<II', d, o)
    o += 8
    props = []
    for _ in range(nprops):
        name = d[o:o + 32].split(b'\0')[0].decode()
        raw = struct.unpack_from('<I', d, o + 32)[0]
        n = raw & 0x7fffffff
        o += 36
        if o + n > len(d):
            raise ValueError('property runs past the tree')
        props.append((name, d[o:o + n], raw >> 31))
        o += (n + 3) & ~3
    kids = []
    for _ in range(nchildren):
        k, o = parse(d, o, depth + 1)
        kids.append(k)
    return {'props': props, 'kids': kids}, o


def name_of(n):
    for k, v, _ in n['props']:
        if k == 'name':
            return v.rstrip(b'\0').decode()
    return ''


def get(n, key):
    for k, v, _ in n['props']:
        if k == key:
            return v
    return None


def child(n, name):
    return next((k for k in n['kids'] if name_of(k) == name), None)


def flat(n):
    out = struct.pack('<II', len(n['props']), len(n['kids']))
    for k, v, flag in n['props']:
        out += k.encode().ljust(32, b'\0') + struct.pack('<I', len(v) | (flag << 31)) + v + b'\0' * (-len(v) % 4)
    for k in n['kids']:
        out += flat(k)
    return out


def scrubbed(key, flag):
    return flag == 1 or key.lower().startswith(SCRUB)


def keep(n, extra_drop=()):
    return [(k, v, 0) for k, v, flag in n['props'] if not scrubbed(k, flag) and k not in extra_drop]


def make(src):
    tree, end = parse(src)
    if end != len(src):
        raise ValueError('bytes after the device tree')
    for key in ('model', 'target-type'):
        if get(tree, key) is None:
            raise ValueError(f'the source tree has no {key}')
    product = child(tree, 'product')
    if product is None:
        raise ValueError('the source tree has no /product')
    root_props = [('name', b'device-tree\0', 0)]
    for key in ('model', 'target-type', 'compatible'):
        v = get(tree, key)
        if v is not None:
            root_props.append((key, v, 0))
    root_props += [('#address-cells', struct.pack('<I', 2), 0), ('#size-cells', struct.pack('<I', 2), 0)]
    kids = []
    p = {'props': keep(product), 'kids': []}
    for name in PRODUCT_CHILDREN:
        c = child(product, name)
        if c is not None:
            p['kids'].append({'props': keep(c), 'kids': []})
    kids.append(p)
    bb = child(tree, 'baseband')
    if bb is not None:
        kids.append({'props': keep(bb), 'kids': []})
    return {'props': root_props, 'kids': kids}


def check(data):
    """xl_machine_tree's own conditions on an identity tree, and nothing left that scrubbing should have removed."""
    tree, end = parse(data)
    if end != len(data):
        raise ValueError('bytes after the device tree')
    product = child(tree, 'product')
    if product is None or get(tree, 'model') is None or get(tree, 'target-type') is None:
        raise ValueError('the identity tree has no model, target-type or /product')
    comp = get(tree, 'compatible')
    if not comp or not comp.split(b'\0')[0]:
        raise ValueError('no board name in compatible')

    def walk(n, path):
        for k, v, flag in n['props']:
            if flag or k.lower().startswith(SCRUB):
                raise ValueError(f'{path}/{k}: a device-specific property')
        for c in n['kids']:
            walk(c, f'{path}/{name_of(c)}')
    walk(tree, '')
    return tree


def unpack(im4p, tool):
    with tempfile.TemporaryDirectory() as t:
        out = os.path.join(t, 'dt.bin')
        subprocess.run([tool, 'image', 'im4p', im4p, out], check=True, stdout=subprocess.DEVNULL)
        with open(out, 'rb') as f:
            return f.read()


def dump(n, depth=0):
    print('  ' * depth + (name_of(n) or '?'))
    for k, v, _ in n['props']:
        if k != 'name':
            printable = len(v) > 1 and v.endswith(b'\0') and all(32 <= c < 127 for c in v[:-1].replace(b'\0', b'|'))
            text = v[:-1].replace(b'\0', b'|').decode() if printable else v[:16].hex()
            print('  ' * (depth + 1) + f'{k} = {text}')
    for c in n['kids']:
        dump(c, depth + 1)


def main(argv):
    tool = os.environ.get('ONEIOS_TOOL', 'oneios-tool')
    args = []
    show = False
    i = 0
    while i < len(argv):
        if argv[i] == '--tool':
            tool = argv[i + 1]; i += 1
        elif argv[i] == '--dump':
            show = True
        else:
            args.append(argv[i])
        i += 1
    if len(args) == 2 and args[0] == '--parse':
        with open(args[1], 'rb') as f:
            tree = check(f.read())
        print(f'ok: {name_of(tree)} model {get(tree, "model")[:-1].decode()}, board {get(tree, "compatible").split(b"\0")[0].decode()}')
        return 0
    if len(args) != 2:
        sys.exit(__doc__)
    src, out = args
    data = open(src, 'rb').read()
    if data[:2] == b'\x30\x82' or b'IM4P' in data[:32]:
        data = unpack(src, tool)
    tree = make(data)
    blob = flat(tree)
    check(blob)
    with open(out, 'wb') as f:
        f.write(blob)
    if show:
        dump(tree)
    print(f'identity: {out}, {len(blob)} bytes ({len(tree["kids"])} nodes: {", ".join(name_of(k) for k in tree["kids"])})')
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
