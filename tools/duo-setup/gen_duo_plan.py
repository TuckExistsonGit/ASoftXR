#!/usr/bin/env python3
"""setup/hosted-duo.json, the iPhone Duo's plan, written from the PC's reference set. Nothing in it is typed by hand but the
constants below. Python 3.11+ (tomllib).

  python3 -I gen_duo_plan.py --set DIR --profile duo.toml --dir duo-dir.json --v54-dir v54-dir.json --kit kit-pins.json
      --kernel DIR --made DIR --hosted27 setup/hosted27.json --out setup/hosted-duo.json

--set       the reference set (manifest.json, app.img, os.img ... beside it are not read, only named)
--manifest  the manifest the phone's set must equal (default: the set's own)
--dir, --v54-dir   the zip directories of the Duo's and the iPhone18,2's IPSW: name -> size, zip, method, crc32
--kit       mk_duo_kit.py's kit-pins.json;  --kernel  the kernel job's folder (kernel.kc, .hashes, .binds.summary)
--made      a folder with identity.adt, launchd.plist (Apple's, from os.img), launchd-jobs.plist (the changed one), kernel.kc.gpuaddon
"""
import argparse
import hashlib
import json
import os
import struct
import tomllib

V54_IPSW = 'https://updates.cdn-apple.com/2026FallFCS/3ec21fa9-1dfa-4f6b-be41-f33b7b00321f/iPhone18,2_27.3_24C69_Restore.ipsw'
V54_SHA384 = '1a6807dc1db172d3ebc285d4968e481df9b114f2278aa4e2d2b0ad0a79703fc36d0737356a17fac5f8480dde5c8fa403'
KC_DECODED = '3295a155360bc25d90ac2ce018e16553a5c9c1e4d2f55e4267f7390f5d2253a2'
KIT_URL = 'https://github.com/alpersamur3/asoft-ios-android/releases/download/kits-0.2.0/'
WORDS = 'oneios-actuator=0 asoft-warm=0 asoft-jobs-cache=1 launchd_unsecure_cache=1 asoft-vm-16k=1'


def pin(path):
    h, n = hashlib.sha256(), 0
    with open(path, 'rb') as f:
        while b := f.read(1 << 20):
            h.update(b)
            n += len(b)
    return {'size': n, 'sha256': h.hexdigest()}


def main():
    p = argparse.ArgumentParser()
    for k in ('set', 'profile', 'dir', 'v54-dir', 'kit', 'kernel', 'made', 'hosted27', 'out'):
        p.add_argument('--' + k, required=True)
    p.add_argument('--manifest')
    p.add_argument('--tables', required=True, help='the folder mk_duo_kit.py took the tables from')
    a = p.parse_args()
    prof = tomllib.load(open(a.profile, 'rb'))
    man = json.load(open(a.manifest or os.path.join(a.set, 'manifest.json')))
    ours, v54 = json.load(open(a.dir)), json.load(open(getattr(a, 'v54_dir')))
    old = json.load(open(a.hosted27))
    kit = json.load(open(a.kit))
    by_path = {f['path']: f for f in man['files']}

    members = []
    ours, v54 = ({e['name']: e for e in d['entries']} for d in (ours, v54))
    for m in prof['member']:
        if m['role'] != 'kernelcache':
            members.append(member(m, ours, prof['image']['files']))
    n = 'kernelcache.release.v54'
    e = v54[n]
    members.append({'name': n, 'role': 'kernelcache', 'component': 'KernelCache', 'bytes': e['size'], 'method': e['method'], 'zipBytes': e['zip'],
                    'crc32': crc(e), 'sha384': V54_SHA384, 'url': V54_IPSW, 'input': True})

    files = []
    order = [m['to'] for m in members if 'to' in m]
    for path in order:
        f = dict(by_path[path])
        spec = {'path': path, 'role': f['role'], 'size': f['size'], 'sha256': f['sha256']}
        if 'hashes' in f:
            h = by_path[f['hashes']]
            spec['hashes'] = {'path': h['path'], 'size': h['size'], 'sha256': h['sha256']}
        spec['entry'] = {k: v for k, v in f.items() if k not in ('path', 'size', 'sha256', 'role')}
        files.append(spec)

    seed, overlay = by_path['data.seed'], []
    for f in man['files']:
        if f['path'].startswith('overlay/'):
            overlay.append({k: f[k] for k in ('path', 'size', 'sha256')})
    head = {k: man[k] for k in man if k not in ('files', 'tweaks')}
    head['tweaks'] = {k: man['tweaks'][k] for k in ('hook', 'hook_sha256', 'commit', 'dirty')}
    # navd stays on: the inner screen's Maps widget looks com.apple.navigationService up without a pause while it is off, and that loop
    # with geod and launchd behind it took three of the eight CPUs (S25, 2026-12-23)
    args = '--no-awake --any-version --keep com.apple.navd'

    kernel = pin(os.path.join(a.kernel, 'kernel.kc'))
    tab = open(os.path.join(a.tables, 'kernel.kc.cachetab'), 'rb').read(2048).split(b'\n')
    tab = {w[0]: w[1] for w in (l.decode('latin-1').split(' ', 1) for l in tab if b' ' in l)}
    sysos = by_path[tab['image']]
    assert tab['build'] == man['build'] and tab['image-hashes'] == by_path[sysos['hashes']]['sha256'], 'the cache table is not of this set'
    isl = open(os.path.join(a.tables, 'cache.x1islands'), 'rb').read(56)
    assert struct.unpack_from('<II', isl) == (0x4c534958, 1) and isl[40:56].hex() == tab['cache-uuid'], 'the islands are not of the cache table\'s cache'

    made = a.made
    out = {
        'format': 1,
        'about': 'iPhone Duo (iPhone19,4, V68AP), iOS 27.3 (24C69) for the hosted XNU mode: what the phone fetches from Apple and the image '
                 'set it makes of it. Written by tools/duo-setup/gen_duo_plan.py from the PC\'s reference set (its manifest.json), the PC\'s '
                 'profile, the two IPSWs\' own zip directories and the kernel kit\'s pins. Same layout as hosted27.json, with these differences: '
                 'the kernelcache comes from the iPhone18,2 IPSW of the same build (the hosted kernel is prelinked against v54), and "duo" '
                 'names what iOS 27 does not have (HostedDuoPlan). NOTHING IS UPLOADED: a debug APK carries the kernel kit (pull-hosted-kit.sh '
                 'duo). -TESTONLY is in its name; whether tables with offsets and hashes of Apple\'s images may be published is not decided.',
        'id': man['id'], 'title': 'iPhone Duo (iPhone19,4, iOS 27.3, 24C69) for the hosted XNU mode', 'system': 'hostedduo',
        'os': man['os'], 'version': man['version'], 'build': man['build'], 'device': man['device'], 'board': man['board'], 'arch': man['arch'],
        'chip_id': man['chip_id'], 'board_id': man['board_id'],
        'source': {'url': man['source']['ipsw_url'], 'bytes': man['source']['ipsw_size'], 'sha256': man['source']['ipsw_sha256'],
                   'sha256-note': 'of the whole IPSW; the phone never has the whole file, so it checks the members', 'members': members},
        'chunk': man['chunk'],
        'manifest': head,
        'seed': {'epoch': 1790621655, 'scale': 3, 'entries': seed['entries'] - seed['added'], 'roottweakArgs': args,
                 'expect': [{'roottweakArgs': args, 'seedSha256': seed['sha256'], 'seedBytes': seed['size'], 'overlay': overlay}]},
        'kit': old['kit'],
        'kernelKit': {
            'url': KIT_URL + kit['name'], 'size': kit['size'], 'sha256': kit['sha256'], 'files': kit['files'],
            'kernelcache': {'member': n, 'decodedSha256': KC_DECODED},
            'result': {'kernel': kernel, 'hashes': pin(os.path.join(a.kernel, 'kernel.kc.hashes')),
                       'summary': pin(os.path.join(a.kernel, 'kernel.kc.binds.summary'))},
            'bootWords': {'words': WORDS, 'about': 'Given only when the set\'s kernel is result.kernel above (HostedBootWords).'}},
        'duo': {
            'about': 'What the "device" step makes beside the set: files of the kernel kit in cfg/ and image/, the identity from the IPSW\'s own '
                     'device tree, and the Metal add-on with the launchd job cache of the phone\'s own os.img (29 jobs made on-demand). The '
                     'tables were made on the PC for the image in madeFor; another image, kernel or cache is refused.',
            'madeFor': {'build': tab['build'], 'image': tab['image'], 'hashes': tab['image-hashes'], 'cacheUuid': tab['cache-uuid'],
                        'fixup': tab['fixup'], 'kernel': kernel['sha256']},
            'files': [
                {'file': 'device/duo.conf', 'to': 'cfg/duo.conf', 'kind': 'conf'},
                {'file': 'device/cache-x1.dpcm', 'to': 'cfg/cache-x1.dpcm', 'kind': 'code-map'},
                {'file': 'device/cache.x1islands', 'to': 'cfg/cache.x1islands', 'kind': 'islands'},
                {'file': 'device/kernel.kc.cachetab', 'to': 'image/kernel.kc.cachetab', 'kind': 'cache-table'},
                {'file': 'device/kernel.kc.gpuaddon.cdhashes', 'to': 'image/kernel.kc.gpuaddon.cdhashes', 'kind': 'cdhashes'}],
            'identity': dict({'from': 'devicetree', 'to': 'cfg/identity.adt'}, **pin(os.path.join(made, 'identity.adt'))),
            'gpuAddon': {'base': 'device/kernel.kc.gpuaddon', 'to': 'image/kernel.kc.gpuaddon', 'jobs': 'device/on-demand-24A446.txt',
                         'cache': '/System/Library/xpc/launchd.plist', 'cachePin': pin(os.path.join(made, 'launchd.plist')),
                         'editedPin': pin(os.path.join(made, 'launchd-jobs.plist')),
                         'reference': pin(os.path.join(made, 'kernel.kc.gpuaddon'))}},
        'files': files,
    }
    with open(a.out, 'w', newline='\n') as f:
        json.dump(out, f, indent=1)
        f.write('\n')


def crc(e):
    c = e['crc32']
    return '%08x' % c if isinstance(c, int) else c.lower().zfill(8)


def member(m, zipdir, places):
    e = zipdir[m['path']]
    assert e['size'] == m['size'] and crc(e) == m['crc32'], m['path'] + ': the profile and the zip directory differ'
    r = {'name': m['path'], 'role': m['role']}
    if 'component' in m:
        r['component'] = m['component']
    r.update(bytes=e['size'], method=e['method'])
    if e['method'] == 8:
        r['zipBytes'] = e['zip']
    r['crc32'] = crc(e)
    for k in ('sha384', 'sha256'):
        if k in m:
            r[k] = m[k]
    if m['path'].endswith('.aea'):
        r['aea'] = True
    if m['role'] in places:
        r['to'] = places[m['role']]
    else:
        r['input'] = True
    return r


main()
