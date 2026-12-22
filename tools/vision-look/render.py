"""Previews of the headset's drawings on the PC, from the app's own Java: DeviceView, VisorArt, VisorShape, MiniDevice and
HostedVisionCrown are compiled with a stand-in for android.graphics (shim/, Java2D) and the bar's vectors are drawn from their XML.
   python render.py OUT-folder GUEST-16x9.png [--before REV]
--before also renders the drawings of a git revision into OUT/before. Java2D is not Skia: gradients, curves and alpha match
closely; a clip's edge is as unsmoothed as on the phone, text and resampling differ a little. Needs a JDK (JAVA_HOME)."""
import glob, os, shutil, subprocess, sys, tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
JAVA = 'app/src/main/java/com/asoft/ios/'
RES = 'app/src/main/res/drawable/'
CLASSES = ['DeviceView', 'MiniDevice', 'MacView', 'Wallpaper', 'ScreenLook', 'ShotDevice', 'HostedVisionCrown', 'HostedCrown',
           'VisorArt', 'VisorShape']
ICONS = ['goggles', 'head', 'home', 'power', 'pin', 'touch', 'off']


def jdk(tool):
    home = os.environ.get('JAVA_HOME', r'C:\Program Files\Android\Android Studio\jbr')
    return os.path.join(home, 'bin', tool)


def build(out, guest, rev):
    tmp = tempfile.mkdtemp()
    try:
        src, res = os.path.join(tmp, 'src'), os.path.join(tmp, 'res')
        os.makedirs(src), os.makedirs(res)
        for rel, into in [(JAVA + c + '.java', src) for c in CLASSES] + [(RES + 'ic_bar_%s.xml' % i, res) for i in ICONS]:
            to = os.path.join(into, os.path.basename(rel))
            if rev is None:
                if os.path.exists(os.path.join(ROOT, rel)):
                    shutil.copy(os.path.join(ROOT, rel), to)
            else:
                got = subprocess.run(['git', '-C', ROOT, 'show', rev + ':' + rel], capture_output=True)
                if got.returncode == 0:
                    open(to, 'wb').write(got.stdout)
        shim = glob.glob(HERE + '/shim/**/*.java', recursive=True)
        if not os.path.exists(os.path.join(src, 'VisorShape.java')):      # an older revision has no other direction to draw
            shim = [f for f in shim if not f.endswith('AltArt.java')]
        files = glob.glob(src + '/*.java') + shim + [HERE + '/Preview.java', HERE + '/SvgPath.java']
        classes = os.path.join(tmp, 'classes')
        subprocess.run([jdk('javac'), '-encoding', 'utf-8', '-nowarn', '-d', classes] + files, check=True)
        os.makedirs(out, exist_ok=True)
        subprocess.run([jdk('java'), '-Djava.awt.headless=true', '-cp', classes, 'Preview', out, guest, res], check=True)
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


if __name__ == '__main__':
    out, guest = sys.argv[1], sys.argv[2]
    build(out, guest, None)
    if '--before' in sys.argv:
        build(os.path.join(out, 'before'), guest, sys.argv[sys.argv.index('--before') + 1])
