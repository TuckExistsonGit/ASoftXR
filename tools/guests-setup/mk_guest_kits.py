#!/usr/bin/env python3
"""The two kits of a guest system's setup (watchOS, iOS 16): deterministic ustar tars and their tables (kit.json).

  python3 -I -B mk_guest_kits.py --system watch|ios16 --xnu XNU.macho --base-kernel-kit DIR --conf FILE --hook FILE
      --imagetool FILE --make-identity FILE --out-dir DIR [--addon FILE [--addon-cdhashes FILE]] [--test NOTE] [--build BUILD]

helper kit  hostedwatch-kit-24S118.tar | hosted16-kit-20H392.tar       text only: OneiOS's imagetool.py, the image hook of the
            system and make-identity.py (the seed job; small enough to be in the APK)
kernel kit  hostedwatch-kernel-kit-24S118[-TESTONLY].tar | hosted16-kernel-kit-20H392[-TESTONLY].tar
            the prelink job's tool and data (the same files as iOS 27's kernel kit: both guests run on the kernel collection
            that is made of iOS 27.0.1's kernelcache, 24A446), the system's own kernel (kernel/xnu.macho, no corecrypto in
            it) and the file that goes into the set beside kernel.kc (xnuhost.conf, and with --addon the Metal add-on)

--base-kernel-kit is a folder with the kit's files of iOS 27 (bin/oneios-tool, oneios/..., kernel/xnu.macho is replaced).
Members are regular files, sorted by name, mode 0644 (0755 for the tool), mtime 0, owner 0, so the same inputs always give
the same tar. A kit made from a kernel that is not the one to release gets --test NOTE: -TESTONLY is in the tar's name and
in the address gen_guest_pins.py writes. kit.json (beside each tar) is what gen_guest_pins.py reads. Nothing is uploaded.
"""
import argparse
import gzip
import hashlib
import json
import os
import sys
import tarfile

SYSTEMS = {
    'watch': {'stem': 'hostedwatch', 'hook': 'image-hook-watchos', 'dir': 'watch', 'build': '24S118'},
    'ios16': {'stem': 'hosted16', 'hook': 'image-hook-ios16', 'dir': 'ios16', 'build': '20H392'},
    # visionOS: the kernel kit is the shape of 0.2.0's (a .tar.gz without the helper VM's tool) and the helper kit is the hook
    # alone (nothing of it is fetched: its pins are part of the seed's recipe)
    'vision': {'stem': 'hostedvision', 'hook': 'image-hook-visionos', 'dir': 'vision', 'build': '24N120', 'lean': True},
}
MAX_TOOL_BYTES = 40 << 20


def sha256(path):
    h = hashlib.sha256()
    with open(path, 'rb') as f:
        for chunk in iter(lambda: f.read(1 << 20), b''):
            h.update(chunk)
    return h.hexdigest()


def gzip_of(path):
    """path.gz, deterministic (no name, time 0); the tar goes."""
    with open(path, 'rb') as f, open(path + '.gz', 'wb') as raw, gzip.GzipFile(filename='', mode='wb', fileobj=raw, mtime=0, compresslevel=9) as z:
        for chunk in iter(lambda: f.read(1 << 20), b''):
            z.write(chunk)
    os.remove(path)
    return path + '.gz'


def write_tar(entries, out):
    """entries: name -> (path, mode). Returns the table of what went in."""
    table = []
    with tarfile.open(out, 'w', format=tarfile.USTAR_FORMAT) as t:
        for name in sorted(entries):
            path, mode = entries[name]
            assert len(name.encode()) <= 100, name
            ti = tarfile.TarInfo(name)
            ti.size, ti.mode, ti.mtime, ti.uid, ti.gid, ti.uname, ti.gname = os.path.getsize(path), mode, 0, 0, 0, '', ''
            with open(path, 'rb') as f:
                t.addfile(ti, f)
            table.append({'path': name, 'size': ti.size, 'sha256': sha256(path)})
    return table


def check_conf(conf):
    """Why the set's xnuhost.conf is not a plain KEY=VALUE file; an empty list when it is."""
    why, seen = [], set()
    with open(conf, encoding='ascii') as f:
        for n, line in enumerate(f, 1):
            line = line.rstrip('\n')
            if not line or line.startswith('#'):
                continue
            key, eq, _ = line.partition('=')
            if not eq or key in seen:
                why.append(f'line {n}: not KEY=VALUE, or {key} a second time')
            seen.add(key)
    return why


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--system', required=True, choices=sorted(SYSTEMS))
    for a in ('xnu', 'base-kernel-kit', 'conf', 'hook', 'out-dir'):
        ap.add_argument('--' + a, required=True)
    ap.add_argument('--imagetool', default='')
    ap.add_argument('--make-identity', default='')
    ap.add_argument('--addon', default='')
    ap.add_argument('--addon-cdhashes', default='')
    ap.add_argument('--test', default='', help='what the test kit is made of (e.g. watch-k5d); puts -TESTONLY in its names')
    ap.add_argument('--build', default='')
    a = ap.parse_args()
    s = SYSTEMS[a.system]
    build = a.build or s['build']
    suffix = '-TESTONLY' if a.test else ''
    base = a.base_kernel_kit
    lean = s.get('lean', False)
    tool = os.path.join(base, 'bin/oneios-tool')
    if not lean:
        if os.path.getsize(tool) > MAX_TOOL_BYTES:
            sys.exit(f'{tool} has symbols ({os.path.getsize(tool)} bytes): strip it first')
        with open(tool, 'rb') as f:
            head = f.read(20)
        if head[:4] != b'\x7fELF' or head[4] != 2 or int.from_bytes(head[18:20], 'little') != 183:
            sys.exit(f'{tool} is not a 64-bit aarch64 ELF')
        if not (a.imagetool and a.make_identity):
            sys.exit('--imagetool and --make-identity are needed')
    why = check_conf(a.conf)
    if why:
        sys.exit(f'{a.conf} does not fit:\n  ' + '\n  '.join(why))
    if a.addon_cdhashes and not a.addon:
        sys.exit('--addon-cdhashes needs --addon')
    if a.addon and a.system == 'vision':
        sys.exit("visionOS's GPU plug-in (GPL, LGPL) is not part of its kernel kit: mk_vision_pair.py makes the two files")

    helper = {f'oneios/userland/{s["hook"]}': (a.hook, 0o755)}
    if not lean:
        helper['oneios/scripts/image/imagetool.py'] = (a.imagetool, 0o644)
        helper['oneios/scripts/image/make-identity.py'] = (a.make_identity, 0o644)
    kernel = {}
    for root, _, names in os.walk(base):
        for n in names:
            path = os.path.join(root, n)
            rel = os.path.relpath(path, base).replace(os.sep, '/')
            if rel == 'kernel/xnu.macho' or (lean and rel == 'bin/oneios-tool'):
                continue
            kernel[rel] = (path, 0o755 if rel == 'bin/oneios-tool' else 0o644)
    assert (lean or 'bin/oneios-tool' in kernel) and 'oneios/kernel/prelink/pairs-24A446.json' in kernel, 'the base kit is not iOS 27 kit'
    kernel['kernel/xnu.macho'] = (a.xnu, 0o644)
    kernel[f'{s["dir"]}/xnuhost.conf'] = (a.conf, 0o644)
    if a.addon:
        kernel[f'{s["dir"]}/kernel.kc.gpuaddon'] = (a.addon, 0o644)
    if a.addon_cdhashes:
        kernel[f'{s["dir"]}/kernel.kc.gpuaddon.cdhashes'] = (a.addon_cdhashes, 0o644)

    os.makedirs(a.out_dir, exist_ok=True)
    for kind, entries, stem, sfx in (('helper', helper, f'{s["stem"]}-kit', ''),
                                     ('kernel', kernel, f'{s["stem"]}-kernel-kit', suffix)):
        name = f'{stem}-{build}{sfx}.tar'
        out = os.path.join(a.out_dir, name)
        table = write_tar(entries, out)
        if lean and kind == 'kernel':
            out = gzip_of(out)
            name += '.gz'
        doc = {'kind': kind, 'build': build, 'name': name, 'size': os.path.getsize(out), 'sha256': sha256(out), 'files': table}
        if a.test and kind == 'kernel':
            doc['test'] = a.test
        with open(out.removesuffix('.gz')[:-4] + '.json', 'w', newline='\n') as f:
            json.dump(doc, f, indent=1)
            f.write('\n')
        print(f'{out}: {len(table)} files, {doc["size"]} bytes, sha256 {doc["sha256"]}')


if __name__ == '__main__':
    main()
