#!/usr/bin/env python3
"""manifest.json for the phone's iOS 16.7.16 set, from the PC set's manifest: the kernel (the Metal kernel; k5 fe396cf7 before it) with its hash list,
identity.adt and xnuhost.conf are listed; every size and SHA-256 is of the file in OUT (the three images are checked against the
source manifest's hashes with --verify-images, which hashes the 8.4 GB)."""
import hashlib, json, os, sys

def sha(path):
    h = hashlib.sha256()
    with open(path, 'rb') as f:
        for b in iter(lambda: f.read(1 << 22), b''):
            h.update(b)
    return h.hexdigest()

src, out = sys.argv[1], sys.argv[2]
verify = '--verify-images' in sys.argv[3:]
m = json.load(open(src))
files = []
for e in m['files']:
    p = e['path']
    f = os.path.join(out, p)
    if p in ('os.img', 'systemos.img', 'app.img', 'data.seed'):
        if os.path.getsize(f) != e['size']:
            sys.exit('%s is %d bytes, the manifest says %d' % (p, os.path.getsize(f), e['size']))
        if verify:
            got = sha(f)
            if got != e['sha256']:
                sys.exit('%s is %s, the manifest says %s' % (p, got, e['sha256']))
            print('sha256 verified', p, got)
    else:
        e['size'] = os.path.getsize(f)
        e['sha256'] = sha(f)
    files.append(e)
def add(path, **kw):
    f = os.path.join(out, path)
    d = {'path': path, 'size': os.path.getsize(f), 'sha256': sha(f)}
    d.update(kw)
    files.append(d)
add('kernel.kc', role='kernel', format='kernel-collection', read_only=True, hashes='kernel.kc.hashes',
    source={'note': 'asoft/ios16-metal-kernel d6bd8bf, k9: 0140-0154, 0160 asoft-timezone, 0161 asoft-memlimit, 0162 10-bit display frames, 0164 asoft-display-ready (kernel 3daabd59; 8a676434 before it)'})
add('kernel.kc.hashes', role='hashes', format='oneios-hash-list-1')
add('identity.adt', role='identity', format='adt')
add('xnuhost.conf', role='conf')
m['files'] = files
m['kernel'] = 'kernel.kc'
m['id'] = 'ios-16.7.16-20H392-iPhone10-3-phone'
json.dump(m, open(os.path.join(out, 'manifest.json'), 'w'), indent=2)
open(os.path.join(out, 'manifest.json'), 'a').write('\n')
# manifest.addon.json: the same with the Metal add-on's two files (role names as the watch's, whose phone run loaded its add-on)
a = json.loads(json.dumps(m))
for name, role in (('kernel.kc.gpuaddon', 'gpu-addon'), ('kernel.kc.gpuaddon.cdhashes', 'gpu-addon-cdhashes')):
    p = os.path.join(out, 'addon', name)
    a['files'].append({'path': name, 'size': os.path.getsize(p), 'sha256': sha(p), 'role': role})
a['id'] = m['id'] + '-metal'
json.dump(a, open(os.path.join(out, 'manifest.addon.json'), 'w'), indent=2)
open(os.path.join(out, 'manifest.addon.json'), 'a').write('\n')
print('manifest.json: %d files; manifest.addon.json: %d files' % (len(files), len(a['files'])))
