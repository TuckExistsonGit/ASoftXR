#!/usr/bin/env python3
"""A macOS Data seed that skips the first-boot setup, made from the plain seed of the image set, for one local account.

  setup_seed.py PLAIN_SEED OUT_SEED ACCOUNT_JSON [EPOCH]
  setup_seed.py --check ACCOUNT_JSON          only the form of the account file

ACCOUNT_JSON is made by the app (the user's own account; this script computes no hash and never sees the password):
  {"format": 1, "name", "realname", "guid" (UUID, upper case), "salt" (64 hex), "iterations", "entropy" (256 hex: PBKDF2-HMAC-SHA512
   of the password, 128 bytes), "kcpassword" (hex, loginwindow's XOR form of the password, or null: no automatic login),
   "wallpaper" (only "sequoia"; an account without the key gets macOS's own default),
   "reopenWindows" (only false: the new Mac does not reopen the last session's windows at login; an account without the key gets
   macOS's own default, on)}
The same account file always gives the same seed: a set made again for a Mac that has data must not get another one, so what is new
for new Macs is asked for by the account and never added to every seed.
Every refusal prints one plain reason on stderr, never a value of the file, and exits non-zero: 2 = the file is not of this form,
3 = the name is one the template has (a user or group of its dslocal) or one macOS keeps (root, a name with a leading "_").

What it adds (what macOS-DroidVM's stage-gpu-plugin.py --setup-done --user does, plus auto-login and no Bluetooth search):
  private/var/db/.AppleSetupDone              loginwindow skips Language Chooser and Setup Assistant
  Library/Managed Preferences/com.apple.SetupAssistant.managed.plist
                                              SkipSetupItems: the new user's first login skips the per-user panes
  Library/Preferences/com.apple.keyboardtype.plist
                                              the hosted keyboard (vendor 0x1af4, product 0x1052) is ANSI (type 40)
  private/var/db/dslocal/nodes/Default/users/NAME.plist
                                              a local administrator, uid 501, staff (SALTED-SHA512-PBKDF2)
  .../groups/admin.plist, staff.plist         NAME added
  Library/LaunchDaemons/com.asoft.user-home.plist
                                              a boot job that makes NAME's home with .skipbuddy before the first login
  Library/Preferences/com.apple.loginwindow.plist, private/etc/kcpassword
                                              automatic login (only with a kcpassword)
  Library/Preferences/com.apple.Bluetooth.plist
                                              no Bluetooth keyboard/mouse search at login when none is attached
  Library/LaunchDaemons/com.asoft.user-home.plist
                                              with "reopenWindows": false the same job (no member added, other bytes) also writes
                                              TALLogoutSavesState=false into NAME's loginwindow preferences, ByHost one included
  Library/User Template/Non_localized/Library/Application Support/com.apple.wallpaper/Store/Index.plist, .../Library/Preferences/
  com.apple.wallpaper.plist                   only with "wallpaper": a new user's desktop and screen saver are Sequoia, a still that
                                              changes with the time of day. macOS's own default is a video: its first frame stops
                                              the screen for minutes (two long shader compiles) and it keeps the desktop at 120 fps

Members that are not changed are copied byte for byte (PAX headers and xattrs untouched). Changed and new members are
appended after them: each parent folder is in the archive already. The output's SHA-256 is taken while it is written
(the helper VM has 3 GB of RAM and the seed is 1.1 GB). The last line printed is one JSON object, with no account value in it:
  {"entries", "kept", "changed", "added", "size", "sha256"}
"""
import datetime
import hashlib
import io
import json
import os
import plistlib
import re
import sys
import tarfile
import uuid

DEFAULT_EPOCH = 1791936000
DSLOCAL = 'private/var/db/dslocal/nodes/Default'
# every pane the new user's first login would show
SKIP_ITEMS = ['Accessibility', 'AdditionalPrivacySettings', 'Appearance', 'AppleID', 'AppStore', 'Biometric', 'Diagnostics',
              'DisplayTone', 'EnableLockdownMode', 'FileVault', 'iCloudDiagnostics', 'iCloudStorage', 'Intelligence', 'Location',
              'OSShowcase', 'Privacy', 'Restore', 'Safety', 'ScreenTime', 'Siri', 'SoftwareUpdate', 'TermsOfAddress', 'TextSize',
              'TOS', 'TouchIDPrompt', 'UnlockWithWatch', 'Wallpaper', 'Welcome']
# what macOS copies into every new home; WallpaperAgent's provider of the default wallpaper; the version of its store's migrations
# (26B131's own value): with a lower one, or none, it runs the old ones, and one of them turns Sequoia into the system default
TEMPLATE = 'Library/User Template/Non_localized/Library'
WALLPAPERS = {'sequoia': 'com.apple.wallpaper.choice.sequoia'}
WALLPAPER_MIGRATIONS = 10
# names macOS keeps whatever the template's dslocal says
RESERVED = {'root', 'daemon', 'nobody', 'guest', 'admin', 'staff', 'wheel', 'shared', 'everyone', 'localaccounts'}
KEYS = {'format', 'name', 'realname', 'guid', 'salt', 'iterations', 'entropy', 'kcpassword'}
OPTIONAL = {'wallpaper', 'reopenWindows'}


class Refusal(Exception):
    """A plain reason (no value of the account file in it) and the exit code."""

    def __init__(self, why, code=2):
        super().__init__(why)
        self.code = code


def hexbytes(v, what, size=None, multiple=None):
    if not isinstance(v, str) or not re.fullmatch(r'(?:[0-9a-fA-F]{2})+', v):
        raise Refusal(f'account file: {what} is not hex')
    b = bytes.fromhex(v)
    if size is not None and len(b) != size:
        raise Refusal(f'account file: {what} has the wrong length')
    if multiple is not None and len(b) % multiple:
        raise Refusal(f'account file: {what} has the wrong length')
    return b


def read_account(path):
    """The account file, checked strictly: the values to use, as bytes where they are bytes."""
    try:
        with open(path, encoding='utf-8') as f:
            a = json.load(f)
    except (OSError, ValueError):
        raise Refusal('account file: cannot be read as JSON') from None
    if not isinstance(a, dict) or set(a) - OPTIONAL != KEYS:
        raise Refusal('account file: the keys are not the ones of format 1')
    if a['format'] != 1 or isinstance(a['format'], bool):
        raise Refusal('account file: format is not 1')
    name = a['name']
    if not isinstance(name, str) or not re.fullmatch(r'[a-z_][a-z0-9_-]{0,30}', name):
        raise Refusal('account file: the name is not a short lower-case name')
    if name.startswith('_') or name in RESERVED:
        raise Refusal('account file: the name is one macOS keeps', 3)
    real = a['realname']
    if not isinstance(real, str) or not 1 <= len(real) <= 255 or any(ord(c) < 32 or 127 <= ord(c) < 160 for c in real):
        raise Refusal('account file: the full name is not 1 to 255 characters without control characters')
    guid = a['guid']
    if not isinstance(guid, str) or not re.fullmatch(r'[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}', guid):
        raise Refusal('account file: guid is not an upper-case UUID')
    it = a['iterations']
    if not isinstance(it, int) or isinstance(it, bool) or not 1000 <= it <= 10_000_000:
        raise Refusal('account file: iterations is not a whole number from 1000 to 10000000')
    kc = a['kcpassword']
    paper = a.get('wallpaper')
    if 'wallpaper' in a and (not isinstance(paper, str) or paper not in WALLPAPERS):
        raise Refusal('account file: wallpaper is not one this script knows')
    reopen = a.get('reopenWindows')
    if 'reopenWindows' in a and reopen is not False:
        raise Refusal('account file: reopenWindows is not false')
    return {'name': name, 'realname': real, 'guid': guid, 'iterations': it,
            'salt': hexbytes(a['salt'], 'salt', 32), 'entropy': hexbytes(a['entropy'], 'entropy', 128),
            'kcpassword': None if kc is None else hexbytes(kc, 'kcpassword', multiple=12), 'wallpaper': paper, 'reopen': reopen}


def template_names(tf):
    """Every user and group name the template's dslocal has: file names and the records' own names."""
    names = set()
    for m in tf.getmembers():
        for kind in ('users', 'groups'):
            prefix = f'{DSLOCAL}/{kind}/'
            if m.name.startswith(prefix) and m.name.endswith('.plist') and m.isreg():
                names.add(m.name[len(prefix):-len('.plist')])
                try:
                    rec = plistlib.loads(tf.extractfile(m).read())
                except Exception:
                    continue
                names.update(str(n) for n in rec.get('name', []) if isinstance(rec.get('name'), list))
    return names


def wallpaper_files(provider, epoch):
    """The wallpaper store of a new user as WallpaperAgent writes it, with @provider where it has 'default', and its settings."""
    when = datetime.datetime.fromtimestamp(epoch, datetime.timezone.utc).replace(tzinfo=None)

    def linked():
        # linked: the desktop and the screen saver are one choice
        return {'Type': 'linked', 'Linked': {'LastSet': when, 'LastUse': when, 'Content': {
            'Choices': [{'Provider': provider, 'Files': [], 'Configuration': b''}], 'Shuffle': '$null', 'EncodedOptionValues': '$null'}}}

    support = TEMPLATE + '/Application Support'
    return {
        support: (None, 0o755),
        support + '/com.apple.wallpaper': (None, 0o755),
        support + '/com.apple.wallpaper/Store': (None, 0o755),
        support + '/com.apple.wallpaper/Store/Index.plist': (plistlib.dumps(
            {'AllSpacesAndDisplays': linked(), 'SystemDefault': linked(), 'Spaces': {}, 'Displays': {}}, fmt=plistlib.FMT_BINARY), 0o644),
        TEMPLATE + '/Preferences/com.apple.wallpaper.plist': (plistlib.dumps(
            {'StoreIndexMigrationVersion': WALLPAPER_MIGRATIONS, 'SonomaFirstRunMigrationPerformed': True}, fmt=plistlib.FMT_BINARY), 0o644),
    }


def new_files(tf, acct, epoch):
    """path -> (content, mode) for every member to write; content None is a folder."""
    name, guid = acct['name'], acct['guid']
    shadow = plistlib.dumps({'SALTED-SHA512-PBKDF2': {'entropy': acct['entropy'], 'iterations': acct['iterations'], 'salt': acct['salt']}},
                            fmt=plistlib.FMT_BINARY)
    user = plistlib.dumps({
        'name': [name], 'realname': [acct['realname']], 'uid': ['501'], 'gid': ['20'], 'home': ['/Users/' + name], 'shell': ['/bin/zsh'],
        'generateduid': [guid], 'passwd': ['********'], 'authentication_authority': [';ShadowHash;HASHLIST:<SALTED-SHA512-PBKDF2>'],
        'ShadowHashData': [shadow], '_writers_passwd': [name], '_writers_realname': [name], '_writers_hint': [name]},
        fmt=plistlib.FMT_BINARY)

    files = {}
    for group in ('admin', 'staff'):
        path = f'{DSLOCAL}/groups/{group}.plist'
        record = plistlib.loads(tf.extractfile(path).read())
        record['users'] = [u for u in record.get('users', []) if u != name] + [name]
        record['groupmembers'] = [g for g in record.get('groupmembers', []) if g != guid] + [guid]
        files[path] = (plistlib.dumps(record, fmt=plistlib.FMT_BINARY), 0o600)
    files[f'{DSLOCAL}/users/{name}.plist'] = (user, 0o600)
    files['private/var/db/.AppleSetupDone'] = (b'', 0o444)
    files['Library/Managed Preferences'] = (None, 0o755)
    files['Library/Managed Preferences/com.apple.SetupAssistant.managed.plist'] = (
        plistlib.dumps({'SkipSetupItems': SKIP_ITEMS}, fmt=plistlib.FMT_XML), 0o644)
    files['Library/Preferences/com.apple.keyboardtype.plist'] = (
        plistlib.dumps({'keyboardtype': {'4178-6900-0': 40}}, fmt=plistlib.FMT_XML), 0o644)
    home = '/Users/' + name
    no_reopen = ''
    if acct['reopen'] is False:
        # "Reopen windows when logging in": loginwindow keeps the box in TALLogoutSavesState of the user's ByHost preferences, named after
        # IOPlatformUUID, which is made per install (the engine's unique-chip-id): the name is only known on the Mac, so this job writes it
        # (PlistBuddy writes the files themselves: the user's cfprefsd is not running before the first login)
        pref = f'{home}/Library/Preferences'
        no_reopen = (f'mkdir -p {pref}/ByHost; U=$(/usr/sbin/ioreg -rd1 -c IOPlatformExpertDevice | '
                     f"sed -n 's/.*\"IOPlatformUUID\" = \"\\([^\"]*\\)\".*/\\1/p'); "
                     f'for f in {pref}/com.apple.loginwindow.plist ${{U:+{pref}/ByHost/com.apple.loginwindow.$U.plist}}; do '
                     f"/usr/libexec/PlistBuddy -c 'Add :TALLogoutSavesState bool false' $f; done; ")
    # the home is made at the first boot, before loginwindow logs in: without it the auto-login shows Setup Assistant
    files['Library/LaunchDaemons/com.asoft.user-home.plist'] = (plistlib.dumps({
        'Label': 'com.asoft.user-home', 'RunAtLoad': True, 'ProgramArguments': ['/bin/sh', '-c',
            f'until id {name}; do sleep 5; done; [ -d {home} ] && exit 0; createhomedir -c -u {name} 2>/dev/null; '
            f'touch {home}/.skipbuddy; {no_reopen}chown -R {name}:staff {home}; ls -la {home}']}, fmt=plistlib.FMT_XML), 0o644)
    if acct['kcpassword'] is not None:
        files['Library/Preferences/com.apple.loginwindow.plist'] = (
            plistlib.dumps({'autoLoginUser': name, 'autoLoginUserUID': 501}, fmt=plistlib.FMT_XML), 0o644)
        files['private/etc/kcpassword'] = (acct['kcpassword'], 0o600)
    files['Library/Preferences/com.apple.Bluetooth.plist'] = (
        plistlib.dumps({'BluetoothAutoSeekKeyboard': 0, 'BluetoothAutoSeekPointingDevice': 0}, fmt=plistlib.FMT_BINARY), 0o644)
    if acct['wallpaper'] is not None:
        files.update(wallpaper_files(WALLPAPERS[acct['wallpaper']], epoch))
    return files


class HashingWriter:
    """A file that hashes what is written to it (tarfile needs write and tell)."""

    def __init__(self, f):
        self.f = f
        self.digest = hashlib.sha256()

    def write(self, data):
        self.digest.update(data)
        return self.f.write(data)

    def tell(self):
        return self.f.tell()

    def flush(self):
        self.f.flush()


def copy_kept(raw, dst, members, files):
    """Copies the members that stay as they are, header and data as stored; returns how many."""
    kept = 0
    for i, m in enumerate(members):
        if m.name in files:
            continue
        end = members[i + 1].offset if i + 1 < len(members) else m.offset_data + ((m.size + 511) // 512) * 512
        raw.seek(m.offset)
        left = end - m.offset
        while left:
            chunk = raw.read(min(left, 8 << 20))
            assert chunk, 'the plain seed ends inside a member'
            dst.write(chunk)
            left -= len(chunk)
        kept += 1
    return kept


def make_seed(src, out, acct, epoch):
    tf = tarfile.open(src)
    members = tf.getmembers()
    by_name = {m.name for m in members}
    if acct['name'] in template_names(tf):
        raise Refusal('the name is a user or group of the template', 3)
    files = new_files(tf, acct, epoch)
    for path in files:
        parent = path.rsplit('/', 1)[0]
        assert parent in by_name or parent in files, 'a new member has no parent folder'
    changed = sum(1 for p in files if p in by_name)
    added = len(files) - changed

    with open(src, 'rb') as raw, open(out, 'wb') as f:
        dst = HashingWriter(f)
        kept = copy_kept(raw, dst, members, files)
        writer = tarfile.open(fileobj=dst, mode='w', format=tarfile.PAX_FORMAT)
        # parents before children
        for path in sorted(files, key=lambda p: (p.count('/'), p)):
            data, mode = files[path]
            info = tarfile.TarInfo(path)
            info.mode, info.uid, info.gid, info.mtime = mode, 0, 0, epoch
            info.uname = info.gname = ''
            if data is None:
                info.type = tarfile.DIRTYPE
                writer.addfile(info)
            else:
                info.size = len(data)
                writer.addfile(info, io.BytesIO(data))
        writer.close()
    digest = dst.digest.hexdigest()

    # read the result back: no name twice, every new member as written
    check = tarfile.open(out)
    names = [m.name for m in check.getmembers()]
    assert len(names) == len(set(names)), 'a member is in the seed twice'
    for path, (data, mode) in files.items():
        m = check.getmember(path)
        assert (data is None) == m.isdir() and (data is None or check.extractfile(m).read() == data), 'a new member does not read back'
    print(json.dumps({'entries': len(names), 'kept': kept, 'changed': changed, 'added': added,
                      'size': os.path.getsize(out), 'sha256': digest}))


def main(argv):
    try:
        if len(argv) == 3 and argv[1] == '--check':
            read_account(argv[2])
            return 0
        if len(argv) not in (4, 5):
            raise Refusal('usage: setup_seed.py PLAIN_SEED OUT_SEED ACCOUNT_JSON [EPOCH]')
        make_seed(argv[1], argv[2], read_account(argv[3]), int(argv[4]) if len(argv) > 4 else DEFAULT_EPOCH)
        return 0
    except Refusal as r:
        print('setup_seed:', r, file=sys.stderr)
        return r.code
    except Exception as e:
        # the type only: an exception's text may hold a path, and a path has the account name in it
        print('setup_seed: failed,', type(e).__name__, file=sys.stderr)
        return 4


if __name__ == '__main__':
    sys.exit(main(sys.argv))
