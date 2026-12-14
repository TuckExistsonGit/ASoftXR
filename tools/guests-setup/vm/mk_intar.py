#!/usr/bin/env python3
"""The in.tar that the app writes for a hosted guest job (watchOS, iOS 16, macOS) (HostedSeedJob / HostedKernelJob shape), made here for the PC test.

  python3 -I mk_intar.py --kit KIT.tar --kitjson KIT.json --prelude PRELUDE --job JOB --out IN.tar
        [--var KEY=VALUE]... [--job-out PATH]... [--disk 'd0 os.img'] [--scratch NAME] [--extra NAME=PATH]...
        [--before-prelude FILE] [--account FILE] [--damage KITPATH] [--no-kit-sums]

ustar only, regular files, modes 0644/0755, mtime 0 (what TarIo.write does). run.sh = "export ASOFT_S=scripts" + the
prelude + the job with {KEY} replaced by VALUE (a plain replace, as the app does). kit/ gets the kit tar's members; kit.sums =
sha256sum lines from the kit's json. --before-prelude puts a test-only snippet (a RAM sampler) ahead of the prelude;
--damage flips one byte of a kit member after kit.sums was written (the failure test of the kit check).
"""
import argparse
import io
import json
import tarfile


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--kit', required=True)
    ap.add_argument('--kitjson', required=True)
    ap.add_argument('--prelude', required=True)
    ap.add_argument('--job', required=True)
    ap.add_argument('--out', required=True)
    ap.add_argument('--var', action='append', default=[])
    ap.add_argument('--job-out', action='append', default=[])
    ap.add_argument('--disk', action='append', default=[])
    ap.add_argument('--scratch', action='append', default=[])
    ap.add_argument('--extra', action='append', default=[])
    ap.add_argument('--before-prelude', default='')
    ap.add_argument('--damage', default='')
    ap.add_argument('--account', default='', help='account.json, put beside run.sh with mode 600')
    ap.add_argument('--no-kit-sums', action='store_true')
    a = ap.parse_args()

    prelude = open(a.prelude, encoding='utf-8').read().replace('\r\n', '\n')
    job = open(a.job, encoding='utf-8').read().replace('\r\n', '\n')
    for v in a.var:
        k, val = v.split('=', 1)
        job = job.replace('{' + k + '}', val)
    pre = open(a.before_prelude, encoding='utf-8').read() if a.before_prelude else ''
    files = [('.job/run', b'run.sh\n', 0o644),
             ('.job/disks', ''.join(d + '\n' for d in a.disk).encode(), 0o644),
             ('.job/out', ''.join(o + '\n' for o in a.job_out).encode(), 0o644),
             ('.job/scratch', ''.join(s + '\n' for s in a.scratch).encode(), 0o644),
             ('run.sh', ('export ASOFT_S=scripts\n' + pre + prelude + '\n' + job).encode(), 0o644)]
    pins = json.load(open(a.kitjson))
    kit_sums = ''.join(f'{f["sha256"]}  {f["path"]}\n' for f in pins['files'])
    with tarfile.open(a.kit, 'r:') as kit:
        names = []
        for m in kit:
            assert m.isreg(), m.name
            data = kit.extractfile(m).read()
            if m.name == a.damage:
                data = bytes([data[0] ^ 1]) + data[1:]
            files.append(('kit/' + m.name, data, m.mode))
            names.append(m.name)
    assert names == [f['path'] for f in pins['files']], 'the kit json lists other files than the tar'
    if not a.no_kit_sums:
        files.append(('kit.sums', kit_sums.encode(), 0o644))
    if a.account:
        files.append(('account.json', open(a.account, 'rb').read(), 0o600))
    for e in a.extra:
        name, path = e.split('=', 1)
        files.append((name, open(path, 'rb').read(), 0o644))
    with tarfile.open(a.out, 'w', format=tarfile.USTAR_FORMAT) as t:
        for name, data, mode in files:
            assert len(name.encode()) <= 100, name
            ti = tarfile.TarInfo(name)
            ti.size, ti.mode, ti.mtime, ti.uid, ti.gid, ti.uname, ti.gname = len(data), mode, 0, 0, 0, '', ''
            t.addfile(ti, io.BytesIO(data))
    print(f'{a.out}: {len(files)} files')


if __name__ == '__main__':
    main()
