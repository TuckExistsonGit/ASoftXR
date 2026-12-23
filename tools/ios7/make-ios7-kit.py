#!/usr/bin/env python3
"""The "ios7" kit: what of iOS 7.1.2's set is ours, in one tar.gz, with no byte of Apple's.
  python3 make-ios7-kit.py --patches patches-11D257.json --slots SLOTS_DIR --out DIR [--plan setup/hosted7.json]
The tar holds patches-11D257.json (the PC's table with the original bytes replaced by their length and SHA-256, and the bytes
that stay or move named by where they are in the original), slots/slotN (our GL engine and shims), and xnuhost.conf (the one
next to this script). --plan rewrites the plan's "kit" block (the tar's and every file's size and SHA-256) and nothing else.
The same inputs give the same bytes. Run it again whenever a slot file or the patch table changes."""
import argparse, gzip, hashlib, io, json, os, re, sys, tarfile

HERE = os.path.dirname(os.path.abspath(__file__))
NAME = 'hosted7-kit-11D257.tar.gz'
URL = 'https://github.com/alpersamur3/asoft-ios-android/releases/download/kits-0.2.0/' + NAME
# words that say nothing about where they came from: nop, ret, zero
COMMON = {bytes.fromhex('1f2003d5'), bytes.fromhex('c0035fd6'), bytes(4)}


def sha(data):
    return hashlib.sha256(data).hexdigest()


def pieces(at, old, new):
    """@new as a list of literal hex strings and [from, length] pieces of @old: what @old already has is not written."""
    unit = 4 if at % 4 == 0 and len(old) % 4 == 0 else 1
    words = {}
    for j in range(0, len(old), 4):
        if unit == 4:
            words.setdefault(old[j:j + 4], j)
    out = []

    def keep(start, n):
        if out and isinstance(out[-1], list) and out[-1][0] + out[-1][1] == start:
            out[-1][1] += n
        else:
            out.append([start, n])

    def put(b):
        if out and isinstance(out[-1], bytearray):
            out[-1] += b
        else:
            out.append(bytearray(b))

    for i in range(0, len(new), unit):
        n = new[i:i + unit]
        if n == old[i:i + unit]:
            keep(i, len(n))
        elif unit == 4 and n not in COMMON and n in words:
            keep(words[n], 4)
        else:
            put(n)
    return [x.hex() if isinstance(x, bytearray) else x for x in out]


def built(parts, old):
    return b''.join(bytes.fromhex(p) if isinstance(p, str) else old[p[0]:p[0] + p[1]] for p in parts)


def hashed_table(table):
    """The PC's table without Apple's bytes: runs [at, {"len", "sha256"}, [pieces], why]."""
    out = {'build': table['build'], 'device': table['device'], 'files': {}}
    for path, f in table['files'].items():
        runs = []
        end = -1
        for at, old, new, why in sorted(f['runs'], key=lambda r: r[0]):
            old, new = bytes.fromhex(old), bytes.fromhex(new)
            if len(old) != len(new) or at < end:
                sys.exit(f'{path}: the run at {at:#x} is of two lengths or overlaps the one before it')
            end = at + len(old)
            parts = pieces(at, old, new)
            if built(parts, old) != new:
                sys.exit(f'{path}: the pieces of the run at {at:#x} do not give its new bytes')
            runs.append([at, {'len': len(old), 'sha256': sha(old)}, parts, why])
        out['files'][path] = {'size': f['size'], 'runs': runs}
    for k in ('entitlements', 'without'):
        if k in table:
            out[k] = table[k]
    return out


def apple_left(table, hashed):
    """Runs whose literal pieces still hold 8 bytes or more that stand in the run's original: there must be none."""
    bad = []
    for path, f in table['files'].items():
        old_of = {at: bytes.fromhex(old) for at, old, _new, _why in f['runs']}
        for at, _old, parts, why in hashed['files'][path]['runs']:
            old = old_of[at]
            for p in parts:
                if isinstance(p, str):
                    b = bytes.fromhex(p)
                    for i in range(0, len(b) - 7, 4):
                        w = b[i:i + 8]
                        if w in old and w.count(0) < 6 and w[:4] not in COMMON and w[4:] not in COMMON:
                            bad.append((path, at, why, w.hex()))
                            break
    return bad


def slots_of(folder):
    names = sorted((n for n in os.listdir(folder) if re.fullmatch(r'slot\d', n)), key=lambda n: int(n[4:]))
    if 'slot0' not in names:
        sys.exit(f'{folder} has no slot0 (our GL engine)')
    return names


def tar_gz(files):
    """A tar.gz of {path: bytes} with nothing of this machine or this hour in it."""
    raw = io.BytesIO()
    with tarfile.open(fileobj=raw, mode='w', format=tarfile.GNU_FORMAT) as t:
        for path in sorted(files):
            e = tarfile.TarInfo(path)
            e.size, e.mode, e.mtime = len(files[path]), 0o644, 0
            t.addfile(e, io.BytesIO(files[path]))
    out = io.BytesIO()
    with gzip.GzipFile(filename='', mode='wb', fileobj=out, compresslevel=9, mtime=0) as z:
        z.write(raw.getvalue())
    return out.getvalue()


def kit_block(tar, files):
    """The plan's "kit" block, indented as the rest of the file (one space a level)."""
    block = {'url': URL, 'size': len(tar), 'sha256': sha(tar),
             'files': [{'path': p, 'size': len(files[p]), 'sha256': sha(files[p])} for p in sorted(files)]}
    return ' "kit": ' + json.dumps(block, indent=1).replace('\n', '\n ') + ','


def set_pins(plan, tar, files):
    with open(plan, encoding='utf-8', newline='') as f:
        text = f.read()
    new, n = re.subn(r'(?ms)^ "kit": \{\n.*?^ \},$', lambda _m: kit_block(tar, files), text)
    if n != 1:
        sys.exit(f'{plan}: not one "kit" block to rewrite')
    with open(plan, 'w', encoding='utf-8', newline='') as f:
        f.write(new)


def main():
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument('--patches', required=True)
    a.add_argument('--slots', required=True)
    a.add_argument('--out', required=True, help='the folder the kit is written into')
    a.add_argument('--plan')
    a = a.parse_args()
    with open(a.patches, encoding='utf-8') as f:
        table = json.load(f)
    hashed = hashed_table(table)
    left = apple_left(table, hashed)
    if left:
        sys.exit(f'original bytes are still written out: {left[:5]}')
    files = {'patches-11D257.json': (json.dumps(hashed, indent=1) + '\n').encode()}
    with open(os.path.join(HERE, 'xnuhost.conf'), 'rb') as f:
        files['xnuhost.conf'] = f.read().replace(b'\r\n', b'\n')
    for n in slots_of(a.slots):
        with open(os.path.join(a.slots, n), 'rb') as f:
            files['slots/' + n] = f.read()
    tar = tar_gz(files)
    os.makedirs(a.out, exist_ok=True)
    path = os.path.join(a.out, NAME)
    with open(path, 'wb') as f:
        f.write(tar)
    if a.plan:
        set_pins(a.plan, tar, files)
    for p in sorted(files):
        print(f'  {p}: {len(files[p])} bytes, {sha(files[p])[:8]}')
    print(f'{path}: {len(tar)} bytes, {sha(tar)}')


if __name__ == '__main__':
    main()
