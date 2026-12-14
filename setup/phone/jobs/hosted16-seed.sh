# The hosted XNU mode's iOS 16 image set, the part that is made on the phone: the Data seed (data.seed), the files of overlay/
# and identity.adt. What OneiOS's build.sh does for iOS 16 between "the images are ready" and "the manifest": copy the OS
# volume's /private/var out of a read-only apfs-fuse mount (tree-copy), run userland/image-hook-ios16 on the copy (Setup
# skipped, no scene watchdogs, no DataMigration, Auto-Lock never, the Data layout a restore leaves), pack the copy as a
# deterministic pax tar (seed-pack); and make-identity.py makes identity.adt of the device tree. Only OneiOS's own files and
# Apple's volumes go in; nothing is fetched (the VM has no network). The SystemOS cryptex (d1) is mounted too: the hook
# checks that the dyld shared cache is in it and records where.
#
# In: d0 = os.img, the OS volume's raw APFS container, read-only (the runner links it at /work/os.img);
#     d1 = systemos.img, the SystemOS cryptex's raw APFS container, read-only (linked at /work/systemos.img);
#     inputs/devicetree.bin = the payload of the IPSW's Firmware/all_flash/DeviceTree.d22ap.im4p (the app decoded the IM4P);
#     kit/ = the kit tar unpacked: oneios/scripts/image/{imagetool.py,make-identity.py}, oneios/userland/image-hook-ios16;
#     kit.sums (optional) = "sha256  path" lines for the kit's files, checked when it is there;
#     scratch folder seedwork (.job/scratch names it): the copy and the seed are too big for /work (RAM).
# Out (the runner lists them in .job/out): seedwork/data.seed, seed.json, hook-info.json, tweaks.json, sums.txt,
#     identity.adt, overlay (a folder).
# Placeholders the runner fills: BUILD (20H392), VERSION (16.7.16), EPOCH (the profile's [data] epoch), SCALE (3), ENTRIES (what
#     tree-copy must report: 9613), COMMIT (the OneiOS commit the manifest names), DIRTY (true or false: what it names).
# Exit codes (the runner decides on a retry by them): 3 = an input is not what the pins say (nothing to retry: the same
#     files give the same answer under TCG); 2 = the job itself is not set up right (a tool, a placeholder or a kit file is
#     missing); 4 = apfs-fuse, tree-copy or seed-pack failed, 5 = the hook or make-identity.py failed, 6 = an output is wrong.
#     Any other code is a tool's own, as it left. Every failure first prints one line "ASOFT: hosted16-fail ...".
#
# What this does not assume (as hosted27-seed.sh): the script's folder or sys.path (python3 -I -B -X utf8; the hook is run as
# a script by that python, so its own folder is not on sys.path either, and it imports only the standard library), a
# clock, git, zstd, xz, curl, perl, jq or the network; that os.img is a file (it is a symlink to /dev/vdX); that seedwork
# is a folder (a symlink to /scratch/seedwork, ext4, which keeps the case-sensitive names of the volume); an empty seedwork.
set -euo pipefail

BUILD={BUILD}
VERSION={VERSION}
EPOCH={EPOCH}
SCALE={SCALE}
ENTRIES={ENTRIES}
COMMIT='{COMMIT}'
DIRTY={DIRTY}
HOOK=image-hook-ios16

PY="python3 -I -B -X utf8"
K=$A/kit
SW=$A/seedwork
MNT=$A/mnt-os
MNS=$A/mnt-sys
R=$MNT/root
RS=$MNS/root
stage=start
watch_pid=
dying=

# die CODE TEXT: the one line the runner shows, then the code
die() {
	local code=$1
	shift
	dying=1
	echo "ASOFT: hosted16-fail $stage: $*"
	exit "$code"
}
# the mount goes whatever happens; an unexpected failure (set -e) still says where it was
cleanup() {
	local rc=$?
	[ -z "$watch_pid" ] || kill "$watch_pid" 2> /dev/null || true
	for m in "$MNT" "$MNS"; do
		if mountpoint -q "$m" 2> /dev/null; then
			fusermount -u "$m" 2> /dev/null || umount "$m" 2> /dev/null || echo "ASOFT: hosted16-warn $m stays mounted"
		fi
	done
	if [ "$rc" != 0 ] && [ -z "$dying" ]; then
		echo "ASOFT: hosted16-fail $stage: exit $rc"
	fi
}
trap cleanup EXIT
last=0
timing() {
	echo "ASOFT: hosted16-time $1 $((SECONDS - last)) s"
	last=$SECONDS
}
# watch LO HI WANT TEXT COMMAND...: progress lines from LO to HI percent while COMMAND (which prints a byte count)
# goes towards WANT bytes; the copy and the pack are one call each and print nothing while they run
watch() {
	local lo=$1 hi=$2 want=$3 text=$4 n pct
	shift 4
	# (the sleep's output goes nowhere: when the caller kills this loop, the sleep that is left must not hold the
	# console's pipe open for the rest of its 15 s)
	while sleep 15 > /dev/null 2>&1; do
		n=$("$@" 2> /dev/null) || continue
		case $n in '' | *[!0-9]*) continue ;; esac
		pct=$((lo + n * (hi - lo) / want))
		[ "$pct" -le "$hi" ] || pct=$hi
		echo "ASOFT: progress $pct $text ($((n / 1048576)) MB so far)"
	done
}
stop_watch() {
	kill "$watch_pid" 2> /dev/null || true
	wait "$watch_pid" 2> /dev/null || true
	watch_pid=
}
fs_used() { df -B1 --output=used "$SW/" | tail -1 | tr -d ' '; }
seed_size() { stat -c %s "$SW/data.seed"; }

# ---- the job itself: placeholders, tools, kit
stage=inputs
progress 1 "Checking the inputs"
case "$BUILD$VERSION$EPOCH$SCALE$ENTRIES$COMMIT$DIRTY" in
*'{'* | *'}'*) die 2 "a placeholder of the job script was not filled in" ;;
esac
[[ $BUILD =~ ^[0-9]+[A-Z][0-9]+[a-z]?$ ]] || die 2 "build '$BUILD' is not a build number"
[[ $VERSION =~ ^[0-9]+(\.[0-9]+)*$ ]] || die 2 "version '$VERSION' is not a version"
[[ $EPOCH =~ ^[0-9]+$ && $ENTRIES =~ ^[0-9]+$ ]] || die 2 "epoch '$EPOCH' or entries '$ENTRIES' is not a number"
[[ $SCALE == 2 || $SCALE == 3 ]] || die 2 "scale '$SCALE' is not 2 or 3"
[[ $COMMIT =~ ^[0-9a-f]{40}$ ]] || die 2 "commit '$COMMIT' is not a full commit hash"
[[ $DIRTY == true || $DIRTY == false ]] || die 2 "dirty '$DIRTY' is not true or false"
for t in apfs-fuse python3 sha256sum fusermount mountpoint df find xargs; do
	command -v "$t" > /dev/null || die 2 "the helper VM has no $t"
done
$PY -c 'import sys; sys.exit(sys.version_info < (3, 11))' || die 2 "python3 is older than 3.11 (tomllib)"
echo "ASOFT: hosted16 python $($PY -c 'import sys; print(sys.version.split()[0])')," \
	"apfs-fuse sha256 $(sha256sum "$(command -v apfs-fuse)" | cut -c1-16)"
for f in oneios/scripts/image/imagetool.py oneios/scripts/image/make-identity.py oneios/userland/$HOOK; do
	[ -f "$K/$f" ] || die 2 "the kit has no $f"
done
if [ -f "$A/kit.sums" ]; then
	(cd "$K" && sha256sum -c --quiet "$A/kit.sums") > /dev/null || die 3 "a kit file is not what kit.sums says"
	echo "ASOFT: hosted16 kit checked against kit.sums ($(wc -l < "$A/kit.sums") files)"
else
	echo "ASOFT: hosted16-warn no kit.sums: the kit files are not checked here"
fi
[ -s "$A/inputs/devicetree.bin" ] || die 2 "no inputs/devicetree.bin"
[ -e "$A/os.img" ] || die 2 "no os.img (disk d0)"
[ -e "$A/systemos.img" ] || die 2 "no systemos.img (disk d1)"
[ "$(head -c 36 "$A/os.img" | tail -c 4)" = NXSB ] || die 3 "os.img is not an APFS container"
[ "$(head -c 36 "$A/systemos.img" | tail -c 4)" = NXSB ] || die 3 "systemos.img is not an APFS container"
timing inputs

# ---- the OS volume, read-only
stage=mount
progress 4 "Opening the iOS 16 volumes"
mountpoint -q "$MNT" 2> /dev/null && fusermount -u "$MNT"
mkdir -p "$MNT"
# volume 0 (os.img has one), owners as stored; no -o allow_other: root reads it
apfs-fuse -o ro "$A/os.img" "$MNT" || die 4 "apfs-fuse cannot open os.img"
[ -d "$R" ] || die 4 "apfs-fuse mounted os.img but there is no volume folder $R"
vers=$($PY - "$R/System/Library/CoreServices/SystemVersion.plist" << 'PY'
import plistlib, sys
try:
    with open(sys.argv[1], 'rb') as f:
        p = plistlib.load(f)
    print(p.get('ProductVersion', '?'), p.get('ProductBuildVersion', '?'))
except Exception as e:
    print('unreadable', type(e).__name__)
PY
) || die 4 "SystemVersion.plist cannot be read"
[ "$vers" = "$VERSION $BUILD" ] || die 3 "os.img is '$vers', the pins say '$VERSION $BUILD'"
[ -d "$R/private/var/mobile" ] || die 3 "os.img has no private/var/mobile: it is not the iOS $VERSION OS volume"
echo "ASOFT: hosted16 os.img is iOS $vers"
mkdir -p "$MNS"
apfs-fuse -o ro "$A/systemos.img" "$MNS" || die 4 "apfs-fuse cannot open systemos.img"
ls "$RS/System/Library/Caches/com.apple.dyld"/dyld_shared_cache_arm64* > /dev/null 2>&1 \
	|| die 3 "systemos.img has no shared cache: it is not the iOS $VERSION SystemOS cryptex"
echo "ASOFT: hosted16 systemos.img holds the shared cache"
timing mount

# ---- start clean (a scratch folder may hold an earlier run's files)
stage=clean
for f in data data.meta.json overlay owners.tsv hook-info.json tweaks.json seed.json data.seed sums.txt identity.adt; do
	rm -rf "${SW:?}/$f"
done
mkdir -p "$SW"

# ---- 1. the copy of /private/var
stage=tree-copy
progress 8 "Copying iOS 16's /private/var"
base=$(fs_used)
copied() { echo $(($(fs_used) - base)); }
watch 8 40 450000000 "Copying iOS 16's /private/var" copied &
watch_pid=$!
copy=$($PY "$K/oneios/scripts/image/imagetool.py" tree-copy "$R/private/var" "$SW/data" "$SW/data.meta.json") \
	|| die 4 "tree-copy of /private/var failed"
stop_watch
echo "$copy"
case $copy in
"copied $ENTRIES entries"*) ;;
*) die 3 "tree-copy said '$copy', the pins say 'copied $ENTRIES entries'" ;;
esac
timing tree-copy

# ---- 2. the hook, with the environment build.sh gives it (the AppOS cryptex is not mounted: the hook never reads it)
stage=hook
progress 42 "Setting up the first start"
mkdir -p "$SW/overlay"
: > "$SW/owners.tsv"
: > "$SW/hook-info.json"
env ONEIOS_HOOK_API=1 ONEIOS_BUILD="$BUILD" ONEIOS_VERSION="$VERSION" ONEIOS_EPOCH="$EPOCH" \
	ONEIOS_OS_ROOT="$R" ONEIOS_SYSTEMOS_ROOT="$RS" ONEIOS_APP_ROOT= ONEIOS_DATA="$SW/data" ONEIOS_OVERLAY="$SW/overlay" \
	ONEIOS_OWNERS="$SW/owners.tsv" ONEIOS_INFO="$SW/hook-info.json" ONEIOS_SCALE="$SCALE" \
	$PY "$K/oneios/userland/$HOOK" || {
	rc=$?
	die 5 "the userland hook failed (exit $rc)"
}
for f in ios16-first-boot.json xnuhost.conf; do
	[ -f "$SW/overlay/userland/$f" ] || die 6 "the hook left no overlay/userland/$f"
done
[ -s "$SW/hook-info.json" ] || die 6 "the hook wrote no hook-info.json"
# what build.sh passes to `manifest --tweaks`: the hook's name in the OneiOS tree, its SHA-256, the commit and the info
$PY - "$K/oneios/userland/$HOOK" "$SW/hook-info.json" "$COMMIT" "$DIRTY" "userland/$HOOK" > "$SW/tweaks.json" << 'PY' || die 6 "tweaks.json"
import hashlib, json, sys
hook, info, commit, dirty, name = sys.argv[1:6]
out = {'hook': name, 'hook_sha256': hashlib.sha256(open(hook, 'rb').read()).hexdigest(), 'commit': commit, 'dirty': dirty == 'true'}
with open(info) as f:
    out['info'] = json.load(f)
print(json.dumps(out))
PY
# the volumes are not read again: apfs-fuse's caches go back to the VM
stage=unmount
for m in "$MNT" "$MNS"; do
	if mountpoint -q "$m" 2> /dev/null; then
		fusermount -u "$m" 2> /dev/null || umount "$m" || die 4 "$m stays mounted"
	fi
done
timing hook

# ---- 3. the seed
stage=seed-pack
progress 50 "Packing the Data seed"
watch 50 85 518440960 "Packing the Data seed" seed_size &
watch_pid=$!
$PY "$K/oneios/scripts/image/imagetool.py" seed-pack "$SW/data" "$SW/data.meta.json" "$SW/data.seed" \
	--epoch "$EPOCH" --owners "$SW/owners.tsv" > "$SW/seed.json" || die 4 "seed-pack failed"
stop_watch
cat "$SW/seed.json"
$PY - "$SW/seed.json" "$ENTRIES" << 'PY' || die 6 "seed.json is not what seed-pack prints"
import json, sys
with open(sys.argv[1]) as f:
    s = json.load(f)
assert s['format'] == 'tar' and s['root'] == '/private/var', s
assert all(isinstance(s[k], int) and s[k] >= 0 for k in ('entries', 'added', 'changed')), s
# the copy's entries are all in the seed, and what the hook added is on top of them
assert s['entries'] == int(sys.argv[2]) + s['added'] and s['added'] > 0, s
PY
[ -s "$SW/data.seed" ] || die 6 "seed-pack made no data.seed"
rm -rf "${SW:?}/data" "${SW:?}/data.meta.json" "${SW:?}/owners.tsv"
timing seed-pack

# ---- 4. identity.adt: the device tree's /product, /baseband and the board name, nothing of the device's own
stage=identity
progress 88 "Making the device description"
$PY "$K/oneios/scripts/image/make-identity.py" "$A/inputs/devicetree.bin" "$SW/identity.adt" > "$SW/identity.log" \
	|| die 5 "make-identity.py failed"
cat "$SW/identity.log"
[ -s "$SW/identity.adt" ] || die 6 "make-identity.py made no identity.adt"
rm -f "$SW/identity.log"
timing identity

# ---- 5. what the runner checks after the unpack
stage=sums
progress 92 "Hashing the seed"
(cd "$SW" && {
	echo data.seed
	echo identity.adt
	find overlay -type f | LC_ALL=C sort
} | xargs -d '\n' sha256sum) > "$SW/sums.txt" || die 6 "sums.txt"
cat "$SW/sums.txt"
timing sums

stage=done
progress 100 "Done"
echo "ASOFT: hosted16 ok: data.seed $(stat -c %s "$SW/data.seed") bytes, $(cut -c1-16 "$SW/sums.txt" | head -1), $(tr -d '\n' < "$SW/seed.json")"
