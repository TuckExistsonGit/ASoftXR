#!/usr/bin/env python3
"""visionOS's two downloads from a set folder of the PC: the kernel kit and, as a file of its own, the GPU plug-in.

  python -I -B tools/guests-setup/mk_vision_pair.py --set D:/visionos-hosted/k17k59 --out-dir OUT [--test k17+kit59]
      [--notices NOTICES.txt] [--base-kit KERNEL-KIT.tar.gz] [--xnu xnu.macho --kernel-result DIR]

The kernel and the plug-in are a pair: this takes both from one set that was run together and rewrites the two entries of
setup/hosted-vision.json ("kernelKit" and "gpuAddon") at once. The plan's reader refuses a plan whose two entries disagree.

--set          the folder of a set: kernel.kc, kernel.kc.hashes, kernel.kc.gpuaddon, kernel.kc.gpuaddon.cdhashes, manifest.json.
               Every one of them must be what manifest.json lists.
--base-kit     an earlier visionOS kernel kit (.tar.gz): its xnu.macho and prelink files. Default: the tar the plan names now, in
               --out-dir or in D:/asoft-android/tmp-vision-setup/kits/{split,out}. Plug-in members in it are left out.
--xnu          the hosted kernel (xnu.macho) of a new pair; default: the base kit's. Needed when the set's kernel.kc is another one
--kernel-result  than the plan's, together with the kernel job's answer for it (kernel.kc, .hashes, .binds.summary), which must be
               the set's kernel byte for byte: that is what shows the xnu.macho makes the set's kernel.
--notices      the notices of the plug-in's parts with the licence texts. It goes into the plug-in package as
               NOTICES-visionos-metal.txt, its sections "--- LICENSE-... ---" also as files of their own. It must name the
               set's plug-in by its SHA-256, so that another plug-in does not ship with these notices. Default:
               D:/visionos-hosted/licences/NOTICES-visionos-metal.txt.
--test NOTE    a test pair: -TESTONLY in both names, NOTE in the plan's "about".

Writes hostedvision-kernel-kit-24N120[-TESTONLY].tar.gz with its .json (gen_guest_pins.py's --kernel-kit-json) and
hostedvision-gpu-addon-24N120[-TESTONLY].tar.gz (the plug-in file and the licence texts), both the same bytes for the same inputs. Nothing is uploaded. Afterwards:
bash pull-hosted-kit.sh vision '' OUT/<kit>, bash pull-gpuaddonvision.sh OUT/<plug-in>, bash pull-setup.sh.
"""
import argparse
import hashlib
import json
import os
import re
import shutil
import sys
import tarfile
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from mk_guest_kits import check_conf, gzip_of, sha256, write_tar  # noqa: E402

REPO = os.path.abspath(os.path.join(HERE, '..', '..'))
BASE = 'https://github.com/alpersamur3/asoft-ios-android/releases/download/kits-0.2.0/'
BUILD = '24N120'
NOTICES = 'NOTICES-visionos-metal.txt'
TEXTS = ('LICENSE-GPL-2.0', 'LICENSE-GPL-3.0', 'LICENSE-LGPL-3.0')
ADDON, LIST, KERNEL, HASHES = 'kernel.kc.gpuaddon', 'kernel.kc.gpuaddon.cdhashes', 'kernel.kc', 'kernel.kc.hashes'
TEST_WORDS = ' THE KERNEL KIT PINNED HERE IS A TEST KIT ('


def fact(path):
    return {'size': os.path.getsize(path), 'sha256': sha256(path)}


def read_cdhashes(path):
    text = open(path, 'rb').read()
    out = []
    for line in text.decode('utf-8').split('\n')[:-1]:
        m = re.fullmatch(r'([0-9a-f]{40}) (\S.*)', line)
        if not m:
            sys.exit(f'{path}: not "<40 hex digits> <name>": {line!r}')
        out.append({'cdhash': m[1], 'name': m[2]})
    # the app writes the list back from the plan (HostedAddon.listText): it must give these very bytes
    if not out or ''.join(f'{e["cdhash"]} {e["name"]}\n' for e in out).encode() != text:
        sys.exit(f'{path}: the list cannot be written back byte for byte')
    return out


def license_sections(text, path):
    """name -> the text under the line "--- name ---", for the licence files the notices refer to; MIT and Apache-2.0 must be
    in the notices too."""
    parts, name = {}, None
    for line in text.split(b'\n'):
        m = re.fullmatch(rb'--- (.+?) ---\r?', line)
        if m:
            name = m[1].decode('utf-8')
            parts[name] = []
        elif line.startswith(b'====='):
            name = None
        elif name:
            parts[name].append(line)
    for need in ('Apache-2.0',) + TEXTS:
        if not any(x.strip() for x in parts.get(need, [])):
            sys.exit(f'{path}: it has no "--- {need} ---" section with the text')
    if not any(k.startswith('MIT') for k in parts) or b'Permission is hereby granted' not in text:
        sys.exit(f'{path}: the MIT licence text is missing')
    return {n: b'\n'.join(parts[n]).strip(b'\r\n') + b'\n' for n in TEXTS}


def find_base(plan, out_dir):
    name = plan['kernelKit']['url'].rsplit('/', 1)[1]
    for d in (out_dir, 'D:/asoft-android/tmp-vision-setup/kits/split', 'D:/asoft-android/tmp-vision-setup/kits/out'):
        p = os.path.join(d, name)
        if os.path.isfile(p) and sha256(p) == plan['kernelKit']['sha256']:
            return p
    sys.exit(f'the kit the plan names ({name}) is not there: give --base-kit')


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('--set', required=True)
    ap.add_argument('--out-dir', required=True)
    ap.add_argument('--notices', default='D:/visionos-hosted/licences/NOTICES-visionos-metal.txt')
    ap.add_argument('--test', default='')
    ap.add_argument('--base-kit', default='')
    ap.add_argument('--xnu', default='')
    ap.add_argument('--kernel-result', default='')
    ap.add_argument('--conf', default=os.path.join(REPO, 'setup', 'phone', 'vision', 'xnuhost.conf'))
    ap.add_argument('--plan', default=os.path.join(REPO, 'setup', 'hosted-vision.json'))
    a = ap.parse_args()
    plan = json.load(open(a.plan, encoding='utf-8'))
    ref = json.load(open(os.path.join(a.set, 'manifest.json'), encoding='utf-8'))
    listed = {f['path']: f for f in ref['files']}
    if ref['build'] != BUILD or plan['build'] != BUILD:
        sys.exit(f'the set is of {ref["build"]}, the plan of {plan["build"]}, this script of {BUILD}')
    got = {}
    for n in (KERNEL, HASHES, ADDON, LIST):
        got[n] = fact(os.path.join(a.set, n))
        if n not in listed or (listed[n]['size'], listed[n]['sha256']) != (got[n]['size'], got[n]['sha256']):
            sys.exit(f'{a.set}/{n} is not the file its manifest.json lists: not one tested set')
    if sha256(a.conf) != listed['xnuhost.conf']['sha256']:
        sys.exit(f'{a.conf} is not the xnuhost.conf the set\'s manifest lists')
    why = check_conf(a.conf)
    if why:
        sys.exit(f'{a.conf} does not fit:\n  ' + '\n  '.join(why))
    with open(os.path.join(a.set, ADDON), 'rb') as f:
        if f.read(8) != b'NGPUADD2':
            sys.exit(f'{a.set}/{ADDON} is not a GPU add-on file')
    cdhashes = read_cdhashes(os.path.join(a.set, LIST))
    notices = open(a.notices, 'rb').read()
    if got[ADDON]['sha256'].encode() not in notices:
        sys.exit(f'{a.notices} does not name the plug-in {got[ADDON]["sha256"]}: these are another plug-in\'s notices')
    texts = license_sections(notices, a.notices)

    new_kernel = got[KERNEL]['sha256'] != plan['kernelKit']['result']['kernel']['sha256']
    if new_kernel and not (a.xnu and a.kernel_result):
        sys.exit('the set has another kernel.kc than the plan: give --xnu (its xnu.macho) and --kernel-result (the kernel job\'s answer)')
    result = dict(plan['kernelKit']['result'])
    if a.kernel_result:
        r = {n: os.path.join(a.kernel_result, n) for n in (KERNEL, HASHES, 'kernel.kc.binds.summary')}
        if fact(r[KERNEL]) != got[KERNEL] or fact(r[HASHES]) != got[HASHES]:
            sys.exit('the kernel job\'s answer is not the set\'s kernel')
        result = {'kernel': got[KERNEL], 'hashes': got[HASHES], 'summary': fact(r['kernel.kc.binds.summary'])}

    os.makedirs(a.out_dir, exist_ok=True)
    suffix = '-TESTONLY' if a.test else ''
    base = a.base_kit or find_base(plan, a.out_dir)
    with tempfile.TemporaryDirectory(dir=a.out_dir) as tmp:
        entries = {}
        with tarfile.open(base, 'r:*') as t:
            for m in t.getmembers():
                if not m.isfile() or m.name.startswith('/') or '..' in m.name.split('/'):
                    sys.exit(f'{base}: not a plain kit: {m.name}')
                if os.path.basename(m.name) in (ADDON, LIST):
                    continue
                if not (m.name == 'kernel/xnu.macho' or m.name == 'vision/xnuhost.conf' or m.name.startswith('oneios/')):
                    sys.exit(f'{base}: {m.name} is no part of the kernel kit')
                p = os.path.join(tmp, str(len(entries)))
                with t.extractfile(m) as src, open(p, 'wb') as dst:
                    shutil.copyfileobj(src, dst)
                entries[m.name] = (p, 0o644)
        if a.xnu:
            entries['kernel/xnu.macho'] = (a.xnu, 0o644)
        entries['vision/xnuhost.conf'] = (a.conf, 0o644)
        tar = os.path.join(a.out_dir, f'hostedvision-kernel-kit-{BUILD}{suffix}.tar')
        table = write_tar(entries, tar)
        kit = gzip_of(tar)
    with tempfile.TemporaryDirectory(dir=a.out_dir) as tmp:
        entries = {ADDON: (os.path.join(a.set, ADDON), 0o644)}
        for name, data in [(NOTICES, notices)] + list(texts.items()):
            p = os.path.join(tmp, name)
            with open(p, 'wb') as f:
                f.write(data)
            entries[name] = (p, 0o644)
        tar = os.path.join(a.out_dir, f'hostedvision-gpu-addon-{BUILD}{suffix}.tar')
        addon_table = write_tar(entries, tar)
        addon = gzip_of(tar)
    doc = {'kind': 'kernel', 'build': BUILD, 'name': os.path.basename(kit), **fact(kit), 'files': table}
    if a.test:
        doc['test'] = a.test
    with open(os.path.join(a.out_dir, f'hostedvision-kernel-kit-{BUILD}{suffix}.json'), 'w', newline='\n') as f:
        json.dump(doc, f, indent=1)
        f.write('\n')

    # both entries of the plan, at once
    kk = plan['kernelKit']
    kk.update(url=BASE + doc['name'], size=doc['size'], sha256=doc['sha256'], files=table, result=result)
    kk['place'] = [p for p in kk['place'] if p['to'] not in (ADDON, LIST)]
    plan['gpuAddon'] = {
        'about': "visionOS's GPU plug-in (the Metal add-on), laid beside the kernel as kernel.kc.gpuaddon with its CDHash list "
                 "(HostedAddonVision). Downloaded apart from the kernel kit (it holds GPL-2.0+ / LGPL-3.0+ code) as \"package\", a "
                 ".tar.gz of the plug-in file and its notices and licence texts; watchOS's and iOS 16's are bare files. No release "
                 "APK carries it. REQUIRED: visionOS has no CPU drawing. \"kernel\" is the kernel collection it was tested with "
                 "(kernelKit.result.kernel); the two change together (mk_vision_pair.py). A debug build carries the package as an "
                 "asset (pull-gpuaddonvision.sh). NOTHING IS UPLOADED YET: the url answers 404 until the owner publishes the file.",
        'file': ADDON, 'size': got[ADDON]['size'], 'sha256': got[ADDON]['sha256'], 'kernel': got[KERNEL]['sha256'],
        'cdhashes': cdhashes,
        'package': {'url': BASE + os.path.basename(addon), **fact(addon), 'files': addon_table},
    }
    about = plan['about'].split(TEST_WORDS)[0]
    if a.test:
        about += TEST_WORDS + a.test + '; -TESTONLY is in its name and address): run mk_vision_pair.py again without --test before this file goes into a release.'
    plan['about'] = about
    order = [k for k in plan if k not in ('gpuAddon', 'files')] + ['gpuAddon', 'files']
    with open(a.plan, 'w', encoding='utf-8', newline='\n') as f:
        json.dump({k: plan[k] for k in order}, f, indent=1, ensure_ascii=False)
        f.write('\n')
    for p in (kit, addon):
        print(f'{p}: {os.path.getsize(p)} bytes, sha256 {sha256(p)}')
    print('kernel kit members: ' + ', '.join(e['path'] for e in table))
    print(f'pair: kernel.kc {got[KERNEL]["sha256"][:8]}, plug-in {got[ADDON]["sha256"][:8]}; {a.plan} rewritten')


if __name__ == '__main__':
    main()
