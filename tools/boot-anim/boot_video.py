#!/usr/bin/env python3
"""AV1 video for a picture pack (the spike behind BootVideo): PNG frames -> one AV1 temporal unit per frame -> an .abv block.

  boot_video.py encode FRAMES_DIR OUT.abv [--crf 32] [--gop 15] [--preset 6] [--keep-ivf OUT.ivf]
  boot_video.py psnr FRAMES_DIR PREFIX [frame ...]     PSNR of PREFIXnnnn.ppm (bootvideo_test output) against FRAMES_DIR/fnnnn.png

FRAMES_DIR holds f0000.png, f0001.png ... (opaque RGB). The .abv layout, big-endian like BootPack, is what a pack carries:
  "ASBV", int version (1), int width, int height, int frames,
  per frame: int offset from the start, int length   (the frame's temporal unit: AV1 "Section 5" low-overhead OBUs, a temporal delimiter
                                                      first, a sequence header in front of every keyframe)
  per frame: one byte, bit 0 = keyframe (decode starts there; a seek flushes the decoder and runs from the last one at or before)
  then the units. Durations stay in the pack's part table: the video has no clock.
Encoder flags match the decoder (bootvideo_core.c): BT.709, limited range, 4:2:0, 8 bit, low-delay prediction (no reordering, so a
unit in gives its picture out), closed GOPs (every keyframe is a clean restart point), scene-change detection off (keys only where --gop says).
"""
import argparse, glob, os, struct, subprocess, sys, tempfile


def obus(unit):
    """(type, start, end) of every OBU of a Section 5 unit."""
    i, out = 0, []
    while i < len(unit):
        h = unit[i]
        t, ext, has_size = (h >> 3) & 15, (h >> 2) & 1, (h >> 1) & 1
        p = i + 1 + ext
        if not has_size:
            out.append((t, i, len(unit)))
            break
        size, shift = 0, 0
        while True:
            b = unit[p]; p += 1
            size |= (b & 0x7F) << shift; shift += 7
            if not b & 0x80:
                break
        out.append((t, i, p + size))
        i = p + size
    return out


def ivf_units(path):
    d = open(path, 'rb').read()
    assert d[:4] == b'DKIF', 'not an ivf'
    hdr = struct.unpack('<H', d[6:8])[0]
    w, h = struct.unpack('<HH', d[12:16])
    p, units = hdr, []
    while p + 12 <= len(d):
        n = struct.unpack('<I', d[p:p + 4])[0]
        units.append(d[p + 12:p + 12 + n])
        p += 12 + n
    return w, h, units


def encode(a):
    frames = sorted(glob.glob(os.path.join(a.frames, 'f*.png')))
    if not frames:
        sys.exit('no f*.png in ' + a.frames)
    ivf = a.keep_ivf or os.path.join(tempfile.mkdtemp(prefix='bv-'), 'v.ivf')
    cmd = ['ffmpeg', '-y', '-v', 'error', '-framerate', '30', '-i', os.path.join(a.frames, 'f%04d.png'),
           '-vf', 'scale=out_color_matrix=bt709:out_range=tv,format=yuv420p', '-c:v', 'libsvtav1', '-crf', str(a.crf),
           '-preset', str(a.preset), '-g', str(a.gop),
           '-svtav1-params', 'pred-struct=1:irefresh-type=2:scd=0:keyint=%d' % a.gop,
           '-colorspace', 'bt709', '-color_primaries', 'bt709', '-color_trc', 'bt709', '-color_range', 'tv', '-f', 'ivf', ivf]
    subprocess.run(cmd, check=True)
    w, h, units = ivf_units(ivf)
    if len(units) != len(frames):
        sys.exit('ffmpeg gave %d units for %d frames: not one unit per frame' % (len(units), len(frames)))
    keys = []
    for u in units:
        types = [t for t, _, _ in obus(u)]
        keys.append(1 if 1 in types else 0)      # a sequence header marks a keyframe's unit
    if not keys[0]:
        sys.exit('first unit is no keyframe')
    n = len(units)
    head = 20 + 8 * n + n
    out = bytearray(b'ASBV' + struct.pack('>iiii', 1, w, h, n))
    off, tab = head, bytearray()
    for u in units:
        tab += struct.pack('>ii', off, len(u)); off += len(u)
    out += tab + bytes(keys) + b''.join(units)
    open(a.out, 'wb').write(out)
    print('%d frames %dx%d, %d keyframes, %d bytes' % (n, w, h, sum(keys), len(out)))


def read_ppm(path):
    import numpy as np
    d = open(path, 'rb').read()
    parts = d.split(b'\n', 3)
    w, h = map(int, parts[1].split())
    return np.frombuffer(parts[3], np.uint8).reshape(h, w, 3)


def psnr(a):
    import numpy as np
    from PIL import Image
    for i in (int(x) for x in a.frame):
        ref = np.asarray(Image.open(os.path.join(a.frames, 'f%04d.png' % i)).convert('RGB')).astype(float)
        got = read_ppm('%s%04d.ppm' % (a.prefix, i)).astype(float)
        mse = ((ref - got) ** 2).mean()
        print('frame %d: PSNR %.2f dB' % (i, 99 if mse == 0 else 10 * np.log10(255 ** 2 / mse)))


if __name__ == '__main__':
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest='cmd', required=True)
    e = sub.add_parser('encode'); e.add_argument('frames'); e.add_argument('out')
    e.add_argument('--crf', type=int, default=32); e.add_argument('--gop', type=int, default=15)
    e.add_argument('--preset', type=int, default=6); e.add_argument('--keep-ivf')
    p = sub.add_parser('psnr'); p.add_argument('frames'); p.add_argument('prefix'); p.add_argument('frame', nargs='+')
    a = ap.parse_args()
    encode(a) if a.cmd == 'encode' else psnr(a)
