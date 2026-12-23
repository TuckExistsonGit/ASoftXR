#!/usr/bin/env python3
"""Writes setup/hosted-watch.json or setup/hosted16.json (the pins of the image set that is made on the phone) from what
exists, nothing typed by hand.

  python3 -I -B gen_guest_pins.py --system watch|ios16 --ref-set DIR --profile TOML --ipsw URL-OR-FILE
      --kit-json KIT.json --kernel-kit-json KKIT.json --kernel-result DIR --seed-result DIR --ios27 hosted27.json [--out FILE]

  --ref-set DIR          the reference set (D:\\watchos-hosted\\image\\24S118-phone or 20H392-phone): manifest.json and the files
  --profile TOML         OneiOS's profile of the system (the member pins: size, CRC-32, SHA-384/256)
  --ipsw                 Apple's file; only its zip directory is read (HTTP range requests, or a local file)
  --kit-json, --kernel-kit-json   the tables mk_guest_kits.py wrote beside the two tars
  --kernel-result DIR    what the kernel job gave in the helper VM: kernel.kc, kernel.kc.hashes, kernel.kc.binds.summary
  --seed-result DIR      what the seed job gave: seed.json, tweaks.json, hook-info.json, sums.txt, data.seed, identity.adt, overlay/
  --ios27 FILE           setup/hosted27.json: both guests are prelinked against iOS 27.0.1's kernelcache (24A446), whose
                         member, address and decoded SHA-256 are taken from it
Style as hosted27.json: json.dump indent 1, LF. A test kit (kernel-kit.json has "test") puts a warning into "about".
Run it again for a new kernel (a new xnu.macho: mk_guest_kits.py, the kernel job, then this); nothing is fetched except the
zip directory and nothing is uploaded; the addresses of the kits are where they will be published and do not exist yet.
"""
import argparse
import hashlib
import json
import os
import sys
import tomllib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from rangezip import open_zip  # noqa: E402

# the folders the visionOS OS volume's /private/var has already (tools/setup-native/src/seedrooms.rs THERE)
ROOMS_BASE = ('MobileAsset/PreinstalledAssetsV2/InstallWithOs/com_apple_MobileAsset_SystemEnvironmentAsset/asoft/System/Library/'
              'Assets/SystemEnvironments/SyntheticEnvironments')
ROOMS_THERE = ('MobileAsset', 'MobileAsset/PreinstalledAssetsV2', 'MobileAsset/PreinstalledAssetsV2/InstallWithOs', 'preferences')


def rooms_members(recipe, extra_dir):
    """The folders and files seedrooms.rs adds to the seed: what the seed's entries count grows by."""
    names = [ROOMS_BASE + '/' + f['path'] for f in recipe['files']]
    for root, _d, fs in os.walk(extra_dir):
        names += [os.path.relpath(os.path.join(root, n), extra_dir).replace(os.sep, '/') for n in fs]
    dirs = {'/'.join(n.split('/')[:i]) for n in names for i in range(1, len(n.split('/')))}
    return len(dirs - set(ROOMS_THERE)) + len(names)


BASE = 'https://github.com/alpersamur3/asoft-ios-android/releases/download/'
# since 0.2.0 every kit and add-on of a release goes into one pre-release, kits-<version> (pass --kits-tag for another)
KITS_TAG = 'kits-0.2.0'
SYSTEMS = {
    'watch': {
        'id': 'hostedwatch', 'stem': 'hostedwatch', 'title': 'watchOS 27.2 (Watch7,1, 24S118) for the hosted XNU mode',
        'hook': 'oneios/userland/image-hook-watchos', 'conf': 'watch/xnuhost.conf',
        # role -> file of the set (the three cryptex images and their trust files exist only for iOS 16)
        'to': {'os': 'os.img', 'trust-static': 'trust/static.trustcache'},
        'inputs': ['devicetree', 'buildmanifest', 'restore'], 'images': ['os'],
    },
    'ios16': {
        'id': 'hosted16', 'stem': 'hosted16', 'title': 'iOS 16.7.16 (iPhone10,3, 20H392) for the hosted XNU mode',
        'hook': 'oneios/userland/image-hook-ios16', 'conf': 'ios16/xnuhost.conf',
        'to': {'os': 'os.img', 'systemos': 'systemos.img', 'app': 'app.img',
               'trust-static': 'trust/static.trustcache', 'trust-system': 'trust/system.trustcache', 'trust-app': 'trust/app.trustcache',
               'roothash-os': 'trust/os.root_hash', 'roothash-system': 'trust/system.root_hash', 'roothash-app': 'trust/app.root_hash'},
        'inputs': ['devicetree', 'buildmanifest', 'restore'], 'images': ['os', 'systemos', 'app'],
    },
    'vision': {
        'id': 'hostedvision', 'stem': 'hostedvision', 'title': 'visionOS 27.2 (RealityDevice14,1, 24N120) for the hosted XNU mode',
        'hook': 'oneios/userland/image-hook-visionos', 'conf': 'vision/xnuhost.conf',
        'to': {'os': 'os.img', 'trust-static': 'trust/static.trustcache'},
        'inputs': ['devicetree', 'buildmanifest', 'restore'], 'images': ['os'],
    },
}

BOOT_WORDS_ABOUT = ("The boot word that this kit's kernel reads (patch 0182: 16 KiB VM pages). The app gives it only when the set's kernel is "
                    "result.kernel above; a set made with an older kit gets none. The menu's \"Fast memory\" turns it off. No gpuAddon here: "
                    "unlike iOS 27's words it needs none.")


def sha256(path):
    h = hashlib.sha256()
    with open(path, 'rb') as f:
        for chunk in iter(lambda: f.read(1 << 20), b''):
            h.update(chunk)
    return h.hexdigest()


def kit_block(kit, kind):
    name = kit['name']
    assert name.endswith(('.tar', '.tar.gz')) and kit['kind'] == kind, (name, kit['kind'], kind)
    tag = KITS_TAG
    return {'url': f'{BASE}{tag}/{name}', 'size': kit['size'], 'sha256': kit['sha256'],
            'files': [{'path': f['path'], 'size': f['size'], 'sha256': f['sha256']} for f in kit['files']]}


def member_entry(m, zinfo, to):
    z = zinfo
    assert z.file_size == m['size'] and f'{z.CRC:08x}' == m['crc32'], m['path']
    e = {'name': m['path'], 'role': m['role']}
    if 'component' in m:
        e['component'] = m['component']
    e['bytes'] = m['size']
    e['method'] = z.compress_type
    if z.compress_type != 0:
        e['zipBytes'] = z.compress_size
    e['crc32'] = m['crc32']
    if m.get('aea'):
        e['aea'] = True
    if m.get('udif'):
        # a UDIF disk image (LZFSE, stored and zero chunks): the phone makes the raw APFS image of it; bytes is the file's size
        e['udif'] = True
    for k in ('sha384', 'sha256'):
        if k in m:
            e[k] = m[k]
    if to:
        e['to'] = to
    else:
        e['input'] = True
    return e


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--system', required=True, choices=sorted(SYSTEMS))
    for a in ('ref-set', 'profile', 'ipsw', 'kit-json', 'kernel-kit-json', 'kernel-result', 'seed-result', 'ios27'):
        ap.add_argument('--' + a, required=True)
    ap.add_argument('--ref-kernel', default='', help='folder with the kernel.kc and kernel.kc.hashes the kernel job must reproduce (default: --ref-set)')
    ap.add_argument('--vm16k', action='store_true', help='the kernel has patch 0182 (16 KiB VM pages): the app gives it asoft-vm-16k=1')
    ap.add_argument('--out', default='')
    ap.add_argument('--rooms', default='', help='visionOS: setup/vision-rooms.json (gen_vision_rooms.py)')
    ap.add_argument('--root-ca', default='', help="visionOS: Apple's root certificate (the asset server's chain ends in it)")
    a = ap.parse_args()
    S = SYSTEMS[a.system]
    ref = json.load(open(os.path.join(a.ref_set, 'manifest.json')))
    refby = {f['path']: f for f in ref['files']}
    prof_bytes = open(a.profile, 'rb').read()
    prof = tomllib.loads(prof_bytes.decode())
    assert hashlib.sha256(prof_bytes).hexdigest() == ref['profile']['sha256'], 'the profile is not the one the reference set was made with'
    kit = json.load(open(a.kit_json))
    kkit = json.load(open(a.kernel_kit_json))
    assert kit['build'] == kkit['build'] == prof['os']['build'] == ref['build']
    ios27 = json.load(open(a.ios27))

    # the IPSW: the zip directory's method and stored size of every member (sizes and CRC-32 must equal the profile's)
    zf, rf, ipsw_size, digest = open_zip(a.ipsw)
    zd = {i.filename: i for i in zf.infolist()}
    assert ipsw_size > 0 and (digest is None or len(digest) == 64)
    ipsw_sha = digest or prof['ipsw']['sha256']
    if prof['ipsw']['size'] not in (0, ipsw_size):
        sys.exit(f'the profile says the IPSW has {prof["ipsw"]["size"]} bytes, Apple has {ipsw_size}')
    if prof['ipsw']['sha256'].strip('0') and prof['ipsw']['sha256'] != ipsw_sha:
        sys.exit('the profile and Apple name another SHA-256 of the IPSW')
    members = []
    for m in prof['member']:
        if m['role'] == 'kernelcache':
            continue   # both guests read iOS 27.0.1's kernelcache (kernelKit.kernelcache), not their own
        to = S['to'].get(m['role'])
        members.append(member_entry(m, zd[m['path']], to))
    # the kernelcache both guests are prelinked against is iOS 27.0.1's: an input member of ANOTHER IPSW ("url" names it; the zip
    # entry's size, CRC-32 and SHA-384 are the ones hosted27.json pins, which were checked against that IPSW's zip directory)
    kmem = dict(next(m for m in ios27['source']['members'] if m['role'] == 'kernelcache'))
    kmem['url'] = ios27['source']['url']
    members.append(kmem)
    by_role = {m['role']: m for m in members}
    assert sorted(by_role) == sorted(list(S['to']) + S['inputs'] + ['kernelcache']), sorted(by_role)

    # files of the set that the phone makes before the jobs: images (with chunk lists), trust files
    files = []
    for role, path in S['to'].items():
        r = refby[path]
        f = {'path': path, 'role': role, 'size': r['size'], 'sha256': r['sha256']}
        if 'hashes' in r:
            h = refby[r['hashes']]
            f['hashes'] = {'path': r['hashes'], 'size': h['size'], 'sha256': h['sha256']}
        f['entry'] = {k: v for k, v in r.items() if k not in ('path', 'size', 'sha256', 'role')}
        assert r['source']['member'] == by_role[role]['name'], path
        files.append(f)
    r = refby['identity.adt']
    # identity.adt is made by the seed job (make-identity.py) of the device tree's payload: not the payload itself
    idf = {'path': 'identity.adt', 'role': 'identity', 'size': r['size'], 'sha256': r['sha256'], 'from': 'devicetree', 'by': 'seed',
           'entry': {k: v for k, v in r.items() if k not in ('path', 'size', 'sha256', 'role')}}
    files.append(idf)
    sr = a.seed_result
    assert sha256(os.path.join(sr, 'identity.adt')) == r['sha256'], 'the seed job made another identity.adt than the reference set has'

    # the seed: what the job must give for the reference set (byte for byte)
    seed_ref = refby['data.seed']
    sj = json.load(open(os.path.join(sr, 'seed.json')))
    assert (sj['entries'], sj['added'], sj['changed']) == (seed_ref['entries'], seed_ref['added'], seed_ref['changed']), sj
    tw = json.load(open(os.path.join(sr, 'tweaks.json')))
    assert tw == ref['tweaks'], 'the hook gave other tweaks than the reference manifest has'
    ov = []
    for p in sorted(x for x in refby if x.startswith('overlay/')):
        assert sha256(os.path.join(sr, p)) == refby[p]['sha256'], p
        ov.append({'path': p, 'size': refby[p]['size'], 'sha256': refby[p]['sha256']})
    assert sha256(os.path.join(sr, 'data.seed')) == seed_ref['sha256']
    scale = tw['info']['scale']
    tree_entries = seed_ref['entries'] - seed_ref['added']
    if a.system == 'vision':
        recipe_bytes = open(a.rooms, 'rb').read()
        recipe = json.loads(recipe_bytes)
        extra = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'setup', 'phone', 'vision', 'seed-extra')
        members_added = rooms_members(recipe, extra)
        tree_entries -= members_added
    seed = {'epoch': prof['data']['epoch'], 'scale': scale, 'entries': tree_entries,
            'hook': S['hook'], 'commit': tw['commit'], 'dirty': tw['dirty'],
            'expect': {'seedSha256': seed_ref['sha256'], 'seedBytes': seed_ref['size'], 'entries': seed_ref['entries'],
                       'added': seed_ref['added'], 'changed': seed_ref['changed'], 'overlay': ov}}
    if a.system == 'vision':
        # (the plan's reader takes the keys in this order: "rooms" after "entries")
        seed = {k: v for k, v in (list(seed.items())[:3] + [('rooms', members_added)] + list(seed.items())[3:])}

    manifest = {k: ref[k] for k in ('format', 'name', 'id', 'os', 'version', 'build', 'device', 'board', 'arch', 'chip_id', 'board_id',
                                    'profile')}
    manifest['source'] = {'ipsw_url': prof['ipsw']['url'], 'ipsw_size': ipsw_size, 'ipsw_sha256': ipsw_sha}
    for k in ('stage', 'chunk', 'data'):
        manifest[k] = ref[k]
    manifest['kernel'] = ref['kernel']
    manifest['tweaks'] = {k: tw[k] for k in ('hook', 'hook_sha256', 'commit', 'dirty')}

    # the kernel kit: its files, the kernelcache it reads (iOS 27.0.1's), what the job must give, what goes into the set
    kk = kit_block(kkit, 'kernel')
    in_kit = {f['path'] for f in kk['files']}
    assert S['conf'] in in_kit
    # the app's conf is the reference set's plus the settings the one engine needs (map-trim=0): every setting of the reference is in it
    def settings(text):
        return [l for l in text.splitlines() if l and not l.startswith('#')]
    kit_conf = settings(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'setup', 'phone', S['conf']), encoding='ascii').read())
    ref_conf_path = os.path.join(a.ref_set, 'xnuhost.conf')
    if a.system == 'vision' and not os.path.isfile(ref_conf_path):
        # (the set's folder of the last kit does not repeat the files that did not change: the conf is the one its manifest lists)
        ref_conf_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'setup', 'phone', S['conf'])
        assert sha256(ref_conf_path) == refby['xnuhost.conf']['sha256'], "setup/phone/vision/xnuhost.conf is not the reference set's"
    ref_conf = settings(open(ref_conf_path, encoding='ascii').read())
    assert [l for l in ref_conf if l not in kit_conf] == [], 'the reference set has settings the kit conf lacks'
    assert hashlib.sha256(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'setup', 'phone', S['conf']), 'rb').read()).hexdigest() == \
        {f['path']: f['sha256'] for f in kk['files']}[S['conf']], 'the kit has another conf than setup/phone/' + S['conf']
    place = [{'file': S['conf'], 'to': 'xnuhost.conf', 'role': refby['xnuhost.conf']['role']}]
    for extra in ('kernel.kc.gpuaddon', 'kernel.kc.gpuaddon.cdhashes'):
        p = f'{S["conf"].split("/")[0]}/{extra}'
        if p in in_kit:
            place.append({'file': p, 'to': extra, 'role': 'gpu-addon' if extra.endswith('gpuaddon') else 'gpu-addon-cdhashes'})
    kr = a.kernel_result
    summary = open(f'{kr}/kernel.kc.binds.summary', 'rb').read()
    # (the FILES of the reference set: iOS 16's manifest.json still names an older kernel than the kernel.kc that is in that folder)
    assert sha256(f'{kr}/kernel.kc') == sha256(os.path.join(a.ref_kernel or a.ref_set, 'kernel.kc')), 'the kernel job made another kernel.kc than the reference set has'
    assert sha256(f'{kr}/kernel.kc.hashes') == sha256(os.path.join(a.ref_kernel or a.ref_set, 'kernel.kc.hashes'))
    kk['build'] = ios27['build']   # the prelink data and the profile in the kit are of this build, not of the guest's
    # the 16 KiB pages' word (HostedBootWords): only for a kernel with patch 0182
    if a.vm16k:
        kk['bootWords'] = {'words': 'asoft-vm-16k=1', 'about': BOOT_WORDS_ABOUT}
    kk['kernelcache'] = {'member': kmem['name'], 'decodedSha256': ios27['kernelKit']['kernelcache']['decodedSha256']}
    kk['result'] = {
        'kernel': {'size': os.path.getsize(f'{kr}/kernel.kc'), 'sha256': sha256(f'{kr}/kernel.kc')},
        'hashes': {'size': os.path.getsize(f'{kr}/kernel.kc.hashes'), 'sha256': sha256(f'{kr}/kernel.kc.hashes')},
        'summary': {'size': len(summary), 'sha256': hashlib.sha256(summary).hexdigest()},
    }
    kk['place'] = place

    name = prof['os']['name']
    about = (
        f"{S['title'].replace(' for the hosted XNU mode', '')} for the hosted XNU mode (OneiOS's xnuhost, rootless, no root): what the phone fetches "
        "from Apple and the image set it makes of it. Written by gen_guest_pins.py (tools/guests-setup) from the reference set of the PC "
        f"({os.path.basename(a.ref_set.rstrip('/\\\\'))}: its manifest.json and files), OneiOS's profile {os.path.basename(a.profile)}, the IPSW's own zip "
        "directory (every size and CRC-32 below equals the profile's) and the two kits' tables; run it again for a new kernel, nothing here is "
        "typed by hand. Same layout as hostedmac.json, with these differences: "
        + ("a watch has one OS volume and no cryptexes (members: the AEA image, its static trust cache, the device tree and the two plists); "
           "the OS image is one 8.97 GB os.img. "
           if a.system == 'watch' else
           "the images are not AEA: os = a UDIF disk image of the IPSW (udif: true: LZFSE, stored and zero chunks) that the phone turns into the raw APFS "
           "os.img, systemos = a deflated member, app as is; arm64 only. ")
        + "members that are inputs have no \"to\"; the kernelcache is one of them but not of this IPSW: both guests are prelinked against iOS 27.0.1's kernelcache "
        "(24A446; its member says \"url\", the IPSW it is fetched from; kernelKit.build is that build) with their own xnu.macho, the same job as iOS 27's. "
        "files[] has identity.adt as well (\"from\": \"devicetree\", \"by\": \"seed\": the seed job makes it of the member's payload with "
        "make-identity.py; the file is not the payload). manifest = the reference manifest's constants (its ipsw_sha256 and ipsw_size are Apple's own, which the "
        "reference may have as placeholders); manifest.tweaks has no info: the hook's own report (hook-info.json) is what the job hands back. "
        "seed = the seed job's constants: epoch is the profile's [data] epoch, entries what tree-copy must report for /private/var, hook the "
        "kit's file whose SHA-256 is tweaks.hook_sha256, commit and dirty what the reference manifest says; expect = the seed and the overlay files "
        "the job must give, byte for byte. kit = imagetool.py, make-identity.py and the hook; kernelKit = the prelink job's tool and data, the "
        "kernel and the files that go into the set beside kernel.kc (place says which file of the kit becomes which file of the set; the Metal "
        "add-on is placed only when the kit has it: the reference set is 2D). "
        "NOTHING IS UPLOADED YET: the addresses of the kits are where they will be published, until then a debug APK carries them "
        "(pull-hosted-kit.sh " + a.system + ").")
    if a.system == 'vision':
        about = (
            'visionOS 27.2 (RealityDevice14,1, 24N120) for the hosted XNU mode: what the phone fetches from Apple and the image set it '
            'makes of it. Written by gen_guest_pins.py (tools/guests-setup) from the PC\'s reference set (its manifest.json and '
            "files), the PC's profile, the IPSW's own zip directory and the two kits' tables; nothing here is typed by hand. Same "
            'layout as hosted-watch.json, with these differences: the seed also holds the six synthetic rooms and one feature flag '
            '(seed.expect is the seed WITH them; "rooms" names the recipe that says which bytes of Apple\'s visionOS Simulator Runtime '
            'they are, rootCa the certificate its asset server is asked through); the kit is the hook alone and is never fetched; '
            'kernelKit places xnuhost.conf alone; the Metal plug-in the set needs (visionOS draws with Metal only) is a file of its own, "gpuAddon", '
            'which mk_vision_pair.py writes together with kernelKit. '
            'NOTHING IS UPLOADED YET: a debug APK carries both files (pull-hosted-kit.sh vision, pull-gpuaddonvision.sh).')
    if kkit.get('test'):
        about += (" THE KERNEL KIT PINNED HERE IS A TEST KIT (" + kkit['test'] + "; -TESTONLY is in its name and address): run "
                  "gen_guest_pins.py again with the released kit's table before this file goes into a release.")

    doc = {
        'format': 1, 'about': about, 'id': ref['id'], 'title': S['title'], 'system': S['id'], 'os': ref['os'],
        'version': ref['version'], 'build': ref['build'], 'device': ref['device'], 'board': ref['board'], 'arch': ref['arch'],
        'chip_id': ref['chip_id'], 'board_id': ref['board_id'],
        'source': {'url': prof['ipsw']['url'], 'bytes': ipsw_size, 'sha256': ipsw_sha,
                   'sha256-note': 'of the whole IPSW (the server answers the same digest in x-amz-meta-digest-sha256); '
                                  'the phone never has the whole file, so it checks the members',
                   'members': members},
        'chunk': ref['chunk'], 'manifest': manifest, 'seed': seed,
        'kit': kit_block(kit, 'helper'), 'kernelKit': kk, 'files': files,
    }
    if a.system == 'vision':
        # the helper kit is the hook's pins alone: nothing of it is fetched, so it has no address
        for k in ('url', 'size', 'sha256'):
            del doc['kit'][k]
        ca = open(a.root_ca, 'rb').read()
        doc['rooms'] = {'recipe': os.path.basename(a.rooms), 'size': len(recipe_bytes), 'sha256': hashlib.sha256(recipe_bytes).hexdigest(),
                        'download': recipe['download']['bytes'], 'bytes': recipe['roomsBytes'],
                        'rootCa': os.path.basename(a.root_ca), 'rootCaSha256': hashlib.sha256(ca).hexdigest()}
    out = a.out or os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'setup',
                                {'watch': 'hosted-watch.json', 'ios16': 'hosted16.json', 'vision': 'hosted-vision.json'}[a.system])
    # the GPU plug-in's entry (iOS 16's gpuAddon: url, size, SHA-256 of a file that is not made here) is kept from the file being rewritten,
    # in front of files[] where it stands
    if os.path.isfile(out):
        with open(out, encoding='utf-8') as f:
            kept = json.load(f).get('gpuAddon')
        if kept is not None:
            doc = {k: v for k, v in doc.items() if k != 'files'} | {'gpuAddon': kept, 'files': doc['files']}
    with open(out, 'w', encoding='utf-8', newline='\n') as f:
        json.dump(doc, f, indent=1, ensure_ascii=False)
        f.write('\n')
    print(f'{out}: {len(members)} members, {len(files)} files, kit {len(doc["kit"]["files"])} files, kernelKit {kk["sha256"][:8]}, '
          f'kernel.kc {kk["result"]["kernel"]["size"]} {kk["result"]["kernel"]["sha256"][:16]}')


if __name__ == '__main__':
    main()
