#!/usr/bin/env python3
"""Turns a picture pack of WebP frames (BootPack version 1 or 2) into the same pack with its frames as one AV1 video
(version 3 or 4, see BootPack.java), for BootVideo's decoder (dav1d).

  pack_video.py IN.pack OUT.pack [--crf 32] [--gop 15] [--preset 4] [--work DIR]

The head (sizes, boxes, parts) and the layout bytes are kept. A frame's file becomes its temporal unit; one byte per frame
after the tables says where the keyframes are. The video's sides are even. A pack with alpha becomes a video twice as wide:
the colours multiplied by the alpha on the left, the alpha as grey on the right (bootvideo_core.c puts them together again).
Needs Python 3 with Pillow and ffmpeg with libsvtav1. The pictures are the pack's own WebP frames decoded, so this costs one
more generation of loss; a render straight into this format would not.
"""
import argparse, io, os, shutil, struct, subprocess, sys, tempfile
from PIL import Image, ImageChops
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from boot_video import ivf_units, obus


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('src'); ap.add_argument('out')
    ap.add_argument('--crf', type=int, default=32); ap.add_argument('--gop', type=int, default=15)
    ap.add_argument('--preset', type=int, default=4); ap.add_argument('--work')
    a = ap.parse_args()
    d = open(a.src, 'rb').read()
    assert d[:4] == b'ASBP', 'not a pack'
    ver = struct.unpack_from('>i', d, 4)[0]
    assert ver in (1, 2), 'version %d is not a WebP pack' % ver
    if ver == 1:
        w = h = struct.unpack_from('>i', d, 8)[0]; parts = struct.unpack_from('>i', d, 12)[0]; at = 16
    else:
        w, h, parts = struct.unpack_from('>iii', d, 8); at = 56
    at += 12 * parts
    n = struct.unpack_from('>i', d, at)[0]; at += 4
    head = bytearray(d[:at]); struct.pack_into('>i', head, 4, ver + 2)
    table = [struct.unpack_from('>ii', d, at + 8 * i) for i in range(n)]
    layout = d[at + 8 * n:at + 9 * n] if ver == 2 else b''
    wp, hp = w + (w & 1), h + (h & 1)
    work = a.work or tempfile.mkdtemp(prefix='packvideo-')
    os.makedirs(work, exist_ok=True)
    try:
        for i, (o, l) in enumerate(table):
            im = Image.open(io.BytesIO(d[o:o + l]))
            if ver == 1:
                canvas = Image.new('RGB', (wp, hp)); canvas.paste(im.convert('RGB'), (0, 0))
            else:
                im = im.convert('RGBA'); al = im.getchannel('A')
                rgb = Image.merge('RGB', [ImageChops.multiply(c, al) for c in im.convert('RGB').split()])
                canvas = Image.new('RGB', (2 * wp, hp)); canvas.paste(rgb, (0, 0)); canvas.paste(Image.merge('RGB', (al, al, al)), (wp, 0))
            canvas.save(os.path.join(work, 'f%04d.png' % i), compress_level=1)
        ivf = os.path.join(work, 'v.ivf')
        subprocess.run(['ffmpeg', '-y', '-v', 'error', '-framerate', '30', '-i', os.path.join(work, 'f%04d.png'),
                        '-vf', 'scale=out_color_matrix=bt709:out_range=tv,format=yuv420p', '-c:v', 'libsvtav1', '-crf', str(a.crf),
                        '-preset', str(a.preset), '-g', str(a.gop),
                        '-svtav1-params', 'pred-struct=1:irefresh-type=2:scd=0:keyint=%d' % a.gop,
                        '-colorspace', 'bt709', '-color_primaries', 'bt709', '-color_trc', 'bt709', '-color_range', 'tv', '-f', 'ivf', ivf],
                       check=True)
        vw, vh, units = ivf_units(ivf)
        assert len(units) == n, 'ffmpeg gave %d units for %d frames' % (len(units), n)
        assert (vw, vh) == ((2 * wp if ver == 2 else wp), hp), 'the video is %dx%d' % (vw, vh)
        keys = bytes(1 if 1 in [t for t, _, _ in obus(u)] else 0 for u in units)     # a sequence header marks a keyframe's unit
        assert keys[0] == 1, 'the first unit is no keyframe'
        off = len(head) + 8 * n + len(layout) + n
        tab = bytearray()
        for u in units:
            tab += struct.pack('>ii', off, len(u)); off += len(u)
        out = bytes(head) + bytes(tab) + layout + keys + b''.join(units)
        open(a.out, 'wb').write(out)
        print('%s: %dx%d, %d frames, %d keyframes, %.2f MB -> %.2f MB' % (os.path.basename(a.out), w, h, n, sum(keys), len(d) / 1e6, len(out) / 1e6))
    finally:
        if not a.work:
            shutil.rmtree(work, ignore_errors=True)


if __name__ == '__main__':
    main()
