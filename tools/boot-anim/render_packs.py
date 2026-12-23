"""Renders the boot screens' picture packs (assets/boot/boot-{watch,ios16,ios7,mac,mac-rooted,mac-back,duo,vision}.pack) from the draft scenes
(droid3d.js + common.js + watch.js / ios16.js / ios7.js / mac.js / duo.js / vision.js here) in a headless Edge or Chrome, and packs them.
   python render_packs.py watch|ios16|ios7|mac|mac-rooted|mac-back|duo|vision|orchard [--three PATH-to-three.min.js] [--out DIR]
The duo pack: --scale 0.6667 --quality 0.95 --alpha-quality 95, then pack_video.py --crf 41 --gop 30 --preset 5.
orchard is the first run's and the what's new screen's picture (orchard.js): it also writes boot-orchard.track (where the apples
hang, which the app draws) and the two apple pictures orchard-apple-{green,red}.webp.
iOS 7's pack: --scale 0.55 --quality 0.95, then pack_video.py --crf 26 --gop 30 --preset 6. Its picture is the whole screen
(ios7.js), drawn under the ring, and has a twelfth part that plays when the guest's first picture came.
The vision pack: --scale 0.6667 --fps 30 --quality 0.95 --alpha-quality 95, then pack_video.py --crf 37 --gop 30 --preset 6.
Needs Python 3, Edge or Chrome, and three.min.js (r1xx build the drafts use; default: $THREE_JS or notes/rebrand/vendor).
The frames are the 3D layer only, on a transparent ground, cropped to the picture's box; the app draws the ring and the texts
(ring under the picture), which is why the pack format is version 2 (see BootPack.java): width, height, the picture's box and
the opening's box in 1/1000 of the ring's radius from its middle, one layout byte per frame.
The Android robot is reproduced or modified from work created and shared by Google and used according to terms described in
the Creative Commons 3.0 Attribution License."""
import http.server, io, json, os, struct, subprocess, sys, tempfile, threading, time, shutil
from PIL import Image
HERE = os.path.dirname(os.path.abspath(__file__))
NAME = sys.argv[1]
THREE = os.environ.get('THREE_JS', r'C:\Users\alper\Desktop\ios-emulator\notes\rebrand\vendor\three.min.js')
OUT = os.path.join(HERE, 'out')
for i, a in enumerate(sys.argv):
    if a == '--three': THREE = sys.argv[i + 1]
    if a == '--out': OUT = sys.argv[i + 1]
QUALITY, ALPHA_Q, FPS, SCALE = 0.72, 30, 30, 2 / 3
for i, a in enumerate(sys.argv):
    if a == '--quality': QUALITY = float(sys.argv[i + 1])
    if a == '--scale': SCALE = float(sys.argv[i + 1])
    if a == '--fps': FPS = int(sys.argv[i + 1])
    if a == '--alpha-quality': ALPHA_Q = int(sys.argv[i + 1])
os.makedirs(OUT, exist_ok=True)
VARIANT, MODE = {'watch': ('watch', 'rootless'), 'ios16': ('ios16', 'rootless'), 'ios7': ('ios7', 'rootless'), 'mac': ('mac', 'rootless'),
                 'mac-rooted': ('mac', 'rooted'), 'mac-back': ('mac', 'back'), 'orchard': ('orchard', 'rootless'),
                 'duo': ('duo', 'rootless'), 'vision': ('vision', 'rootless')}[NAME]
# visionOS: the composition of 1920 with 240 more on each side, its orchard fills a panel wider than 16:9
SIZE = {'mac': '[1920,1080]', 'vision': '[2400,1080]', 'duo': '[1920,1080]', 'orchard': '[1080,1440]', 'ios7': '[1320,2640]'}.get(VARIANT, '[1080,1920]')
rd = lambda p: open(p, encoding='utf-8').read().replace('</script>', '<\\/script>')
page = ('<!doctype html><html><meta charset="utf-8"><body><script>window.KIT_SIZE=%s;window.PACK={mode:%s,scale:%s,fps:%s};window.BRAND="ASoftware"</script>' % (SIZE, json.dumps(MODE), SCALE, FPS)
        + ''.join('<script>%s</script>' % rd(p) for p in (THREE, os.path.join(HERE, 'droid3d.js'), os.path.join(HERE, 'common.js'), os.path.join(HERE, VARIANT + '.js'), os.path.join(HERE, 'pack-driver.js')))
        + '</body></html>').encode('utf-8')
got, meta, hole, done = {}, {}, [], threading.Event(); result = {}
class H(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        self.send_response(200); self.send_header('Content-Type', 'text/html'); self.send_header('Content-Length', str(len(page))); self.end_headers(); self.wfile.write(page)
    def do_POST(self):
        b = self.rfile.read(int(self.headers['Content-Length']))
        if self.path == '/done': result['msg'] = b.decode(); done.set()
        elif self.path == '/meta': meta.update(json.loads(b))
        elif self.path == '/hole': hole.extend(json.loads(b))
        elif self.path == '/track': meta['track'] = json.loads(b)
        elif self.path.startswith('/apple/'):
            im = Image.open(io.BytesIO(b)).convert('RGBA').crop((40, 220, 1040, 1220)).resize((360, 360), Image.LANCZOS); im.save(os.path.join(OUT, 'orchard-apple-%s.webp' % self.path[7:]), 'WEBP', quality=88)
        else:
            _, _, i, p = self.path.split('/'); o = io.BytesIO()
            Image.open(io.BytesIO(b)).save(o, 'WEBP', quality=int(QUALITY * 100), alpha_quality=ALPHA_Q, method=4); got[int(i)] = (o.getvalue(), int(p))
        self.send_response(204); self.send_header('Content-Length', '0'); self.end_headers()
srv = http.server.ThreadingHTTPServer(('127.0.0.1', 0), H); threading.Thread(target=srv.serve_forever, daemon=True).start()
edge = next(p for p in (r'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe', r'C:\Program Files\Google\Chrome\Application\chrome.exe') if os.path.exists(p))
prof = tempfile.mkdtemp(); t0 = time.time()
pr = subprocess.Popen([edge, '--headless=new', '--user-data-dir=' + prof, '--no-first-run', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist',
                       '--window-size=' + SIZE.strip('[]'), 'http://127.0.0.1:%d/' % srv.server_port], stderr=subprocess.DEVNULL)
while not done.wait(20):
    if time.time() - t0 > 5400: break
    print('frames', len(got), '/', meta.get('frames'), flush=True)
# Edge's first process hands over to another one: all that run on this profile are ended, or each render leaves one behind
if os.name == 'nt':
    subprocess.run(['powershell', '-NoProfile', '-Command', "Get-CimInstance Win32_Process | Where-Object { $_.Name -in 'msedge.exe','chrome.exe' -and $_.CommandLine -like '*%s*' } | ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }" % os.path.basename(prof)], stderr=subprocess.DEVNULL)
pr.terminate(); time.sleep(1); shutil.rmtree(prof, ignore_errors=True)
assert result.get('msg') == 'ok' and len(got) == meta['frames'], (result, len(got), meta.get('frames'))
R = 450.0                                     # the ring's radius in frame pixels at the drafts' 1080 px frame (150 units of 3 px)
rx, ry = meta['ring']; x0, y0, x1, y1 = meta['rect']; ow, oh = meta['out']
rel = lambda v, c: int(round((v - c) / R * 1000))
parts = [(n, ms) for n, ms in meta['counts']]
flags = (0 if VARIANT == 'ios7' else 1) | (2 if hole else 0)        # 1: drawn over the ring (not a full screen picture)
hb = [rel(hole[0], rx), rel(hole[1], ry), rel(hole[2], rx), rel(hole[3], ry)] if hole else [0, 0, 0, 0]
h = b'ASBP' + struct.pack('>iiiii', 2, ow, oh, len(parts), flags) + struct.pack('>4i', rel(x0, rx), rel(y0, ry), rel(x1, rx), rel(y1, ry)) + struct.pack('>4i', *hb)
f = 0
for n, ms in parts: h += struct.pack('>iii', f, n, ms); f += n
n = meta['frames']; assert f + 1 == n, (f, n)
h += struct.pack('>i', n); at = len(h) + 8 * n + n
for i in range(n): h += struct.pack('>ii', at, len(got[i][0])); at += len(got[i][0])
h += bytes(got[i][1] for i in range(n))
fn = os.path.join(OUT, 'boot-%s.pack' % NAME)
open(fn, 'wb').write(h + b''.join(got[i][0] for i in range(n)))
print(fn, n, 'frames', at, 'bytes', 'box', meta['rect'], 'out', meta['out'], 'hole', hole, 'in %.0f s' % (time.time() - t0))

if 'track' in meta:
    # where the apples hang, in 1/1000 of the ring's radius from the middle as the picture's box is: x, y of the stalk's top and the size of
    # one scene unit; "hook": the four at the end, "at FRAME": the first one's way from the jar to its bough
    line = lambda p: '%d %d %.3f' % (rel(p[0], rx), rel(p[1], ry), p[2] / R * 1000)
    with open(os.path.join(OUT, 'boot-orchard.track'), 'w', newline='\n') as o:
        for p in meta['track']['hooks']: o.write('hook %s\n' % line(p))
        for i, p in enumerate(meta['track']['at']):
            if p[2] > 0: o.write('at %d %s\n' % (i, line(p)))
