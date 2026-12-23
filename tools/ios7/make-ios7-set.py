#!/usr/bin/env python3
"""The iOS 7.1.2 set as the app takes it: what `asoft-setup ios7-image` made (os.img, data.seed, data.container, trust, overlay), plus the kernel, its
hash list and the set's xnuhost.conf, and a manifest.json that lists them all.
  python3 make-ios7-set.py IMAGE_DIR KERNEL.kc OUT_DIR
The kernel is iOS 16's, unchanged (setup/hosted16.json, kernelKit.result.kernel): any other file is refused. os.img is linked, not copied, where the
two folders are on one file system. OUT_DIR must not exist."""
import hashlib, json, os, shutil, struct, sys

HERE = os.path.dirname(os.path.abspath(__file__))
CHUNK = 1 << 20

def sha(path):
    h = hashlib.sha256()
    with open(path, 'rb') as f:
        for b in iter(lambda: f.read(CHUNK), b''): h.update(b)
    return h.hexdigest()

def hash_list(path, out):       # oneios-hash-list-1 (HostedHashList.java)
    size = os.path.getsize(path); n = (size + CHUNK - 1) // CHUNK
    with open(path, 'rb') as f, open(out, 'wb') as o:
        o.write(b'OIHL1\0\0\0' + struct.pack('<IIQQ', CHUNK, 1, size, n))
        for b in iter(lambda: f.read(CHUNK), b''): o.write(hashlib.sha256(b).digest())

def main(image, kernel, out):
    pin = json.load(open(os.path.join(HERE, '../../setup/hosted16.json'), encoding='utf-8'))['kernelKit']['result']
    if (os.path.getsize(kernel), sha(kernel)) != (pin['kernel']['size'], pin['kernel']['sha256']):
        sys.exit(f'{kernel} is not the kernel setup/hosted16.json pins ({pin["kernel"]["sha256"][:8]})')
    m = json.load(open(os.path.join(image, 'manifest.json')))
    if m['build'] != '11D257' or m['kernel'] is not None: sys.exit('not an iOS 7 image folder without a kernel')
    os.mkdir(out)
    for e in m['files']:
        src, dst = os.path.join(image, e['path']), os.path.join(out, e['path'])
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        try: os.link(src, dst)
        except OSError: shutil.copyfile(src, dst)
        if (os.path.getsize(dst), sha(dst)) != (e['size'], e['sha256']): sys.exit(f'{e["path"]} is not what its manifest says')
    if 'setup' in m:            # what an update of the set needs (Ios7Update.java); the manifest names it outside its list of files
        shutil.copyfile(os.path.join(image, m['setup']['undo']), os.path.join(out, m['setup']['undo']))
    shutil.copyfile(kernel, os.path.join(out, 'kernel.kc'))
    hash_list(os.path.join(out, 'kernel.kc'), os.path.join(out, 'kernel.kc.hashes'))
    if sha(os.path.join(out, 'kernel.kc.hashes')) != pin['hashes']['sha256']: sys.exit("the kernel's hash list is not the pinned one")
    shutil.copyfile(os.path.join(HERE, 'xnuhost.conf'), os.path.join(out, 'xnuhost.conf'))
    def entry(p, role, **more): return {'path': p, 'size': os.path.getsize(os.path.join(out, p)), 'sha256': sha(os.path.join(out, p)), 'role': role, **more}
    m['kernel'] = 'kernel.kc'
    m['files'] += [entry('kernel.kc', 'kernel', format='kernel-collection', read_only=True, hashes='kernel.kc.hashes'),
                   entry('kernel.kc.hashes', 'hashes', format='oneios-hash-list-1'), entry('xnuhost.conf', 'conf')]
    with open(os.path.join(out, 'manifest.json'), 'w', newline='\n') as f: json.dump(m, f, indent=2); f.write('\n')
    print(f'{out}: {len(m["files"])} files, {sum(e["size"] for e in m["files"]) >> 20} MiB')

if __name__ == '__main__':
    if len(sys.argv) != 4: sys.exit(__doc__)
    main(*sys.argv[1:])
