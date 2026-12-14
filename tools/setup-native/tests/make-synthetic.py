#!/usr/bin/env python3
"""A small synthetic iOS 27 OS volume (folders) and Data copy for comparing the Python image-hook with the Rust port (compare-hook.sh).
  python3 -I make-synthetic.py OUTDIR KIT_CONFIG_DIR
The root has the paths the hook reads (SystemVersion.plist, sbin/launchd, the launchd cache, jetsam properties, staged system apps);
the Data copy has plists of both forms, a type clash (True where the tweak wants 1), a stale MobileGestalt cache and a link."""
import os
import plistlib
import sys
import tomllib

out, cfgdir = sys.argv[1], sys.argv[2]
root, data = os.path.join(out, 'root'), os.path.join(out, 'data')
with open(os.path.join(cfgdir, 'daemons.toml'), 'rb') as f:
    d = tomllib.load(f)
labels = list(d['keep']['labels'])[:10]
for name, g in d['group'].items():
    labels += g['labels'][:6] if name != 'fewest' else g['labels'][:2]
labels += list(d['replace']['labels'])[:3]
labels += ['com.apple.not.in.policy.%d' % i for i in range(4)]
labels = sorted(set(labels))
present = labels[::2] + ['com.apple.SpringBoard']


def w(path, data_, mode=0o644):
    p = os.path.join(root, path)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, 'wb') as f:
        f.write(data_)
    os.chmod(p, mode)


w('System/Library/CoreServices/SystemVersion.plist', plistlib.dumps(
    {'ProductBuildVersion': '24A446', 'ProductName': 'iOS', 'ProductVersion': '27.0.1'}, fmt=plistlib.FMT_XML))
w('sbin/launchd', b'\xcf\xfa\xed\xfe' + b'\0' * 28, 0o755)
cache = {'LaunchDaemons': {}, 'LaunchAgents': {}, 'Version': 7}
for i, label in enumerate(sorted(set(present))):
    cache['LaunchDaemons' if i % 3 else 'LaunchAgents'][f'/System/Library/LaunchDaemons/{label}.plist'] = {
        'Label': label, 'ProgramArguments': ['/usr/libexec/x'], 'RunAtLoad': i % 2 == 0, 'Nice': 0.5, 'Blob': b'\x01\x02', 'uid': plistlib.UID(5)}
w('System/Library/xpc/launchd.plist', plistlib.dumps(cache, fmt=plistlib.FMT_BINARY))
forced = {present[1]: {'DisableAllowed': False, 'Other': 1}, present[2]: {'DisableAllowed': True}, 'com.apple.nobody': {'DisableAllowed': False}}
w('System/Library/LaunchDaemons/com.apple.jetsamproperties.V54.plist', plistlib.dumps(
    {'Version4': {'Daemon': {'Override': forced}, 'XPCService': {'Override': {present[3]: {'DisableAllowed': False}}}, 'Other': 5}, 'Version3': 'text'},
    fmt=plistlib.FMT_BINARY))
w('System/Library/LaunchDaemons/com.apple.jetsamproperties.D37.plist', plistlib.dumps({'Version4': {}}, fmt=plistlib.FMT_BINARY))
w('System/Library/LaunchDaemons/com.apple.other.plist', b'x')
for app in ('Weather.app', 'Notes.app', 'Stocks.app'):
    os.makedirs(os.path.join(root, 'private/var/staged_system_apps', app), exist_ok=True)
w('private/var/staged_system_apps/readme.txt', b'x')

dp = lambda p: os.path.join(data, p)
os.makedirs(dp('preferences'), exist_ok=True)
os.makedirs(dp('mobile/Library/Preferences'), exist_ok=True)
os.makedirs(dp('containers/Shared/SystemGroup/systemgroup.com.apple.mobilegestaltcache/Library/Caches'), exist_ok=True)
with open(dp('mobile/Library/Preferences/com.apple.purplebuddy.plist'), 'wb') as f:
    f.write(plistlib.dumps({'SetupDone': False, 'Other': [1, 2.5, 'x', True], 'SetupVersion': 3.0}, fmt=plistlib.FMT_XML))
with open(dp('mobile/Library/Preferences/com.apple.springboard.plist'), 'wb') as f:
    f.write(plistlib.dumps({'SBAutoLockTime': 1, 'when': __import__('datetime').datetime(2026, 1, 2, 3, 4, 5), 'data': b'abc' * 40, 'u': 'café'}, fmt=plistlib.FMT_BINARY))
with open(dp('preferences/com.apple.mobile.keybagd.plist'), 'wb') as f:
    f.write(plistlib.dumps({'x': {'y': [True, False]}}, fmt=plistlib.FMT_BINARY))
with open(dp('containers/Shared/SystemGroup/systemgroup.com.apple.mobilegestaltcache/Library/Caches/com.apple.MobileGestalt.plist'), 'wb') as f:
    f.write(b'stale')
os.makedirs(dp('mobile/tmp'), exist_ok=True)
os.symlink('mobile/tmp', dp('tmpalias'))
os.makedirs(dp('db'), exist_ok=True)
print(len(present), 'jobs in the cache')
