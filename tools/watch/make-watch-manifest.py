#!/usr/bin/env python3
"""manifest.json (2D) and manifest.addon.json for the phone's watchOS set, from the PC set's manifest: the kernel is the k3 one
(its size, SHA-256 and chunk list), identity.adt and xnuhost.conf are listed, every size and SHA-256 is of the file in OUT.
os.img's hash is taken from the source manifest; --verify-os hashes the 9 GB file and refuses a difference."""
import hashlib, json, os, sys

def sha(path):
    h = hashlib.sha256()
    with open(path, 'rb') as f:
        for b in iter(lambda: f.read(1 << 22), b''):
            h.update(b)
    return h.hexdigest()

src, out = sys.argv[1], sys.argv[2]
verify_os = '--verify-os' in sys.argv[3:]
m = json.load(open(src))
files = []
for e in m['files']:
    p = e['path']
    f = os.path.join(out, p)
    if p == 'os.img':
        if verify_os:
            got = sha(f)
            if got != e['sha256']:
                sys.exit('os.img is %s, the manifest says %s' % (got, e['sha256']))
            print('os.img sha256 verified', got)
        assert os.path.getsize(f) == e['size']
    else:
        e['size'] = os.path.getsize(f)
        e['sha256'] = sha(f)
    files.append(e)
by = {e['path']: e for e in files}
by['kernel.kc']['source'] = {'note': 'asoft/watch-hosted k5 kernel collection (0130, the dot-pitch driver, 0160 asoft-timezone, 0161 asoft-memlimit)'}
files.append({'path': 'identity.adt', 'size': os.path.getsize(os.path.join(out, 'identity.adt')),
              'sha256': sha(os.path.join(out, 'identity.adt')), 'role': 'identity', 'format': 'adt'})
files.append({'path': 'xnuhost.conf', 'size': os.path.getsize(os.path.join(out, 'xnuhost.conf')),
              'sha256': sha(os.path.join(out, 'xnuhost.conf')), 'role': 'conf'})
m['files'] = files
m['id'] = 'watchos-27.2-24S118-Watch7-1-phone'
json.dump(m, open(os.path.join(out, 'manifest.json'), 'w'), indent=2)
open(os.path.join(out, 'manifest.json'), 'a').write('\n')
a = json.loads(json.dumps(m))
for name, role in (('kernel.kc.gpuaddon', 'gpu-addon'), ('kernel.kc.gpuaddon.cdhashes', 'gpu-addon-cdhashes')):
    p = os.path.join(out, 'addon', name)
    a['files'].append({'path': name, 'size': os.path.getsize(p), 'sha256': sha(p), 'role': role})
json.dump(a, open(os.path.join(out, 'manifest.addon.json'), 'w'), indent=2)
open(os.path.join(out, 'manifest.addon.json'), 'a').write('\n')
print('manifest.json: %d files; manifest.addon.json: %d files' % (len(m['files']), len(a['files'])))
