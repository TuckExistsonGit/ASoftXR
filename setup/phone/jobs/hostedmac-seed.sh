# The hosted XNU mode's macOS image set, the part that is made on the phone: the Data seed (data.seed). What OneiOS's
# build.sh does for macOS between "the images are ready" and "the manifest" (no hook, no overlay): copy
# System/Library/Templates/Data of the OS volume out of a read-only apfs-fuse mount (tree-copy), pack the copy as a
# deterministic pax tar (seed-pack, the plain seed), then our setup_seed.py makes the final seed from it: the first-boot
# setup skipped, a local account with automatic login. Only OneiOS's imagetool.py, our setup_seed.py and Apple's OS volume
# go in; nothing is fetched (the VM has no network). The account is the user's own: the app puts account.json (name, full
# name, ids, the password's PBKDF2 and loginwindow forms; never the password) into the in.tar beside run.sh, and nothing of it is
# printed here, named in a path that is printed, or written to seed.json and sums.txt.
#
# In: d0 = os.img, the OS volume's raw APFS container, read-only (the runner links it at /work/os.img);
#     kit/ = the kit tar unpacked: oneios/scripts/image/imagetool.py, asoft/setup_seed.py;
#     kit.sums (optional) = "sha256  path" lines for the kit's files, checked when it is there;
#     account.json (next to run.sh, mode 600) = the account setup_seed.py puts into the seed;
#     scratch folder seedwork (.job/scratch names it): the copy and the two seeds are 1.1 GB each, too big for /work (RAM).
# Out (the runner lists them in .job/out): seedwork/data.seed, seedwork/seed.json, seedwork/sums.txt.
# Placeholders the runner fills: BUILD (26B131), EPOCH (the profile's [data] epoch), ENTRIES (what tree-copy must report:
#     19289), PLAIN_SHA256 (the plain seed's SHA-256: 69ac5b88...; another one means the template was not read right).
# Exit codes (the runner decides on a retry by them): 3 = an input is not what the pins say (nothing to retry: the
#     same files give the same answer under TCG; the plain seed and an account name the template has included); 2 = the job
#     itself is not set up right (a tool, a placeholder, a kit file or account.json is missing or of the wrong form);
#     4 = apfs-fuse, tree-copy or seed-pack failed, 5 = setup_seed.py failed, 6 = an output is wrong.
#     Any other code is a tool's own, as it left. Every failure first prints one line "ASOFT: hostedmac-fail ...".
#
# What this does not assume (as hosted27-seed.sh): the script's folder or sys.path (python3 -I -B -X utf8), a clock, git,
# zstd, xz, curl, perl, jq or the network; that os.img is a file (it is a symlink to /dev/vdX, so no .dmg name and no stat
# on its size); that seedwork is a folder (a symlink to /scratch/seedwork, ext4); an empty seedwork (a rerun starts by
# removing what an earlier run left).
# Scratch space counts on a phone: the APFS mount goes as soon as the copy is made, the copy as soon as it is packed, the
# plain seed as soon as the final seed is made. At most two 1.1 GB files are on the disk at a time.
set -euo pipefail

BUILD={BUILD}
EPOCH={EPOCH}
ENTRIES={ENTRIES}
PLAIN_SHA256={PLAIN_SHA256}
VERSION=27.2.1

PY="python3 -I -B -X utf8"
K=$A/kit
SW=$A/seedwork
MNT=$A/mnt-os
R=$MNT/root
DATA=System/Library/Templates/Data
stage=start
watch_pid=
dying=

# die CODE TEXT: the one line the runner shows, then the code
die() {
	local code=$1
	shift
	dying=1
	echo "ASOFT: hostedmac-fail $stage: $*"
	exit "$code"
}
unmount() {
	if mountpoint -q "$MNT" 2> /dev/null; then
		fusermount -u "$MNT" 2> /dev/null || umount "$MNT" 2> /dev/null || echo "ASOFT: hostedmac-warn $MNT stays mounted"
	fi
}
# the mount goes whatever happens; an unexpected failure (set -e) still says where it was
cleanup() {
	local rc=$?
	rm -f "$A/account.json"
	[ -z "$watch_pid" ] || kill "$watch_pid" 2> /dev/null || true
	unmount
	if [ "$rc" != 0 ] && [ -z "$dying" ]; then
		echo "ASOFT: hostedmac-fail $stage: exit $rc"
	fi
}
trap cleanup EXIT
fs_used() {
	local n
	n=$(df -B1 --output=used "$SW/" 2> /dev/null | tail -1 | tr -d ' ') || n=
	echo "${n:-0}"
}
# timing LABEL: the seconds since the last call and what the scratch disk holds
last=0
timing() {
	echo "ASOFT: hostedmac-time $1 $((SECONDS - last)) s, scratch $(($(fs_used) / 1048576)) MB"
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
seed_size() { stat -c %s "$SW/plain.seed"; }

# ---- the job itself: placeholders, tools, kit
stage=inputs
progress 1 "Checking the inputs"
case "$BUILD$EPOCH$ENTRIES$PLAIN_SHA256" in
*'{'* | *'}'*) die 2 "a placeholder of the job script was not filled in" ;;
esac
[[ $BUILD =~ ^[0-9]+[A-Z][0-9]+[a-z]?$ ]] || die 2 "build '$BUILD' is not a build number"
[[ $EPOCH =~ ^[0-9]+$ && $ENTRIES =~ ^[0-9]+$ ]] || die 2 "epoch '$EPOCH' or entries '$ENTRIES' is not a number"
[[ $PLAIN_SHA256 =~ ^[0-9a-f]{64}$ ]] || die 2 "plain seed sha256 is not a sha256"
for t in apfs-fuse python3 sha256sum fusermount mountpoint df stat; do
	command -v "$t" > /dev/null || die 2 "the helper VM has no $t"
done
$PY -c 'import sys; sys.exit(sys.version_info < (3, 11))' || die 2 "python3 is older than 3.11 (tomllib)"
echo "ASOFT: hostedmac python $($PY -c 'import sys; print(sys.version.split()[0])')," \
	"apfs-fuse sha256 $(sha256sum "$(command -v apfs-fuse)" | cut -c1-16)"
for f in oneios/scripts/image/imagetool.py asoft/setup_seed.py; do
	[ -f "$K/$f" ] || die 2 "the kit has no $f"
done
if [ -f "$A/kit.sums" ]; then
	(cd "$K" && sha256sum -c --quiet "$A/kit.sums") > /dev/null || die 3 "a kit file is not what kit.sums says"
	echo "ASOFT: hostedmac kit checked against kit.sums ($(wc -l < "$A/kit.sums") files)"
else
	echo "ASOFT: hostedmac-warn no kit.sums: the kit files are not checked here"
fi
[ -s "$A/account.json" ] || die 2 "no account.json"
# the form of the account, before the half hour of copying (the reason it prints holds no value of the file)
rc=0
reason=$($PY "$K/asoft/setup_seed.py" --check "$A/account.json" 2>&1) || rc=$?
# (exit 3 = a name macOS keeps: the app's form should not have let it through, and it is not a job set up wrong)
[ "$rc" = 0 ] || die $((rc == 3 ? 3 : 2)) "${reason:-account.json is not of the form setup_seed.py reads}"
[ -e "$A/os.img" ] || die 2 "no os.img (disk d0)"
[ "$(head -c 36 "$A/os.img" | tail -c 4)" = NXSB ] || die 3 "os.img is not an APFS container"
timing inputs

# ---- the OS volume, read-only
stage=mount
progress 4 "Opening the macOS volume"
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
[ -d "$R/$DATA/private/var" ] || die 3 "os.img has no $DATA/private/var: it is not the macOS $VERSION OS volume"
echo "ASOFT: hostedmac os.img is macOS $vers"
timing mount

# ---- start clean (a scratch folder may hold an earlier run's files)
stage=clean
for f in data data.meta.json plain.seed data.seed seed.json sums.txt; do
	rm -rf "${SW:?}/$f"
done
mkdir -p "$SW"

# ---- 1. the copy of the Data template
stage=tree-copy
progress 8 "Copying macOS's Data template"
base=$(fs_used)
copied() { echo $(($(fs_used) - base)); }
watch 8 45 1140000000 "Copying macOS's Data template" copied &
watch_pid=$!
copy=$($PY "$K/oneios/scripts/image/imagetool.py" tree-copy "$R/$DATA" "$SW/data" "$SW/data.meta.json") \
	|| die 4 "tree-copy of $DATA failed"
stop_watch
echo "$copy"
case $copy in
"copied $ENTRIES entries"*) ;;
*) die 3 "tree-copy said '$copy', the pins say 'copied $ENTRIES entries'" ;;
esac
# the volume is not read again: apfs-fuse's caches go back to the VM
stage=unmount
unmount
mountpoint -q "$MNT" 2> /dev/null && die 4 "the OS volume stays mounted"
timing tree-copy

# ---- 2. the plain seed
stage=seed-pack
progress 46 "Packing the Data seed"
watch 46 70 1138073600 "Packing the Data seed" seed_size &
watch_pid=$!
# no owner rules (build.sh's owners.tsv is empty without a hook); the file is there as it is for the PC build
: > "$SW/owners.tsv"
$PY "$K/oneios/scripts/image/imagetool.py" seed-pack "$SW/data" "$SW/data.meta.json" "$SW/plain.seed" \
	--epoch "$EPOCH" --owners "$SW/owners.tsv" > "$SW/plain.json" || die 4 "seed-pack failed"
stop_watch
cat "$SW/plain.json"
[ -s "$SW/plain.seed" ] || die 6 "seed-pack made no plain seed"
grep -q "\"entries\": $ENTRIES, \"added\": 0, \"changed\": 0" "$SW/plain.json" || die 6 "seed-pack did not pack the $ENTRIES entries of the copy as they are"
rm -rf "${SW:?}/data" "${SW:?}/data.meta.json" "${SW:?}/owners.tsv"
plain=$(sha256sum "$SW/plain.seed" | cut -d' ' -f1)
echo "ASOFT: hostedmac plain seed $(stat -c %s "$SW/plain.seed") bytes, sha256 $plain"
[ "$plain" = "$PLAIN_SHA256" ] || die 3 "the plain seed is $plain, the pins say $PLAIN_SHA256"
timing seed-pack

# ---- 3. the final seed: the first-boot setup skipped, the local account
stage=setup-seed
progress 80 "Making the Data seed for the account"
# (its refusals are plain reasons on stderr: the console shows them)
rc=0
$PY "$K/asoft/setup_seed.py" "$SW/plain.seed" "$SW/data.seed" "$A/account.json" "$EPOCH" > "$SW/setup-seed.json" || rc=$?
[ "$rc" != 3 ] || die 3 "the account name is one the template or macOS has"
[ "$rc" = 0 ] || die 5 "setup_seed.py failed (exit $rc)"
rm -f "$SW/plain.seed" "$SW/plain.json"
cat "$SW/setup-seed.json"
# seed.json as seed-pack writes it, with setup_seed.py's counts (what the manifest lists for the seed)
$PY - "$SW/setup-seed.json" "$ENTRIES" "$SW/data.seed" > "$SW/seed.json" << 'PY' || die 6 "the answer of setup_seed.py is not what it should be"
import json, os, sys
with open(sys.argv[1]) as f:
    s = json.load(f)
entries = int(sys.argv[2])
assert all(isinstance(s[k], int) and s[k] >= 0 for k in ('entries', 'kept', 'changed', 'added', 'size')), s
# the copy's entries are all in the seed, and what was added is on top of them
assert s['entries'] == entries + s['added'] and s['added'] > 0 and s['changed'] > 0, s
assert s['size'] == os.path.getsize(sys.argv[3]) and s['size'] % 512 == 0, s
print(json.dumps({'format': 'tar', 'root': '/private/var', 'entries': s['entries'], 'added': s['added'], 'changed': s['changed']}))
PY
cat "$SW/seed.json"
timing setup-seed

# ---- 4. what the runner checks after the unpack
stage=sums
progress 90 "Hashing the seed"
sum=$(sha256sum "$SW/data.seed" | cut -d' ' -f1)
[ "$sum" = "$($PY -c 'import json,sys; print(json.load(open(sys.argv[1]))["sha256"])' "$SW/setup-seed.json")" ] \
	|| die 6 "data.seed is not the file setup_seed.py hashed while it wrote it"
echo "$sum  data.seed" > "$SW/sums.txt"
rm -f "$SW/setup-seed.json"
cat "$SW/sums.txt"
timing sums

stage=done
progress 100 "Done"
echo "ASOFT: hostedmac ok: data.seed $(stat -c %s "$SW/data.seed") bytes, $(cut -c1-16 "$SW/sums.txt" | head -1), $(tr -d '\n' < "$SW/seed.json")"
