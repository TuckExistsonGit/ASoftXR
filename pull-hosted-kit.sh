#!/bin/bash
# The hosted XNU setup's two kits into a debug build's assets (app/src/debug/assets/hosted):
#   bash pull-hosted-kit.sh [path of hosted27-kit-24A446.tar] [path of hosted27-kernel-kit-24A446.tar]
#   bash pull-hosted-kit.sh mac [path of hostedmac-kit-26B131.tar] [path of hostedmac-kernel-kit-26B131.tar]
#   bash pull-hosted-kit.sh vision [ignored] [kernel kit tar]   visionOS's (setup/hosted-vision.json) kernel kit (default folder:
#                                       tmp-vision-setup/kits/lockk68; its helper kit is the hook's pins alone and is never fetched; its GPU plug-in is
#                                       another file: pull-gpuaddonvision.sh)
#   bash pull-hosted-kit.sh watch|ios16 [helper kit tar] [kernel kit tar]   watchOS's (setup/hosted-watch.json) and iOS 16's (setup/hosted16.json)
#                                       two kits, made by tools/guests-setup/mk_guest_kits.py (default folder: native-speed/guests16k/kits, where all three
#                                       kernel kits with 16 KiB pages are until they are uploaded)
#   bash pull-hosted-kit.sh ios7 [helper kit tar.gz] [kernel kit tar.gz]   iOS 7's (setup/hosted7.json): our files, made by
#                                       tools/ios7/make-ios7-kit.py --out DIR --plan setup/hosted7.json, and iOS 16's kernel kit
#   bash pull-hosted-kit.sh duo [helper kit tar] [kernel kit tar]   the iPhone Duo's (setup/hosted-duo.json): iOS 27's helper kit and its own
#                                       kernel kit, made by tools/duo-setup/mk_duo_kit.py (default folder: /d/asoft-duo/setup/kit-rel), not uploaded
# The second form is macOS's two kits (setup/hostedmac.json, made by tmp-macos-setup/kits/mk-mac-kits.py): the helper kit is
# OneiOS's imagetool.py and our setup_seed.py, the kernel kit is the prelink tool and data, the kernel and the files that go into
# the set beside kernel.kc. The first form is unchanged. A test kit (-TESTONLY in its name) is taken only when the pins name it.
# The helper kit (OneiOS's hook scripts and the iOS binaries built from its tree, one tar) and the kernel kit (the hosted
# layer the phone builds the kernel collection with). The kit steps then take each tar from the APK instead of a download
# (PhoneSetupHosted.kitAsset, kernelKitAsset), checked against the same pins: their size and SHA-256 must be the ones
# setup/hosted27.json pins. The files are gitignored and go into debug builds only: a release does not carry them (most people
# never set iOS 27 up), its setup downloads them from the urls setup/hosted27.json pins.
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
if [ "${1:-}" = mac ]; then
    shift
    JSON=$HERE/setup/hostedmac.json
    DIR=/c/asoft-runs/native-speed/guests16k/kits
elif [ "${1:-}" = watch ]; then
    shift
    JSON=$HERE/setup/hosted-watch.json
    DIR=/c/asoft-runs/native-speed/guests16k/kits
elif [ "${1:-}" = ios7 ]; then
    shift
    JSON=$HERE/setup/hosted7.json
    # the helper kit is tools/ios7/make-ios7-kit.py's; the kernel kit is iOS 16's
    DIR=/d/ios7/tmp/setup/kit
elif [ "${1:-}" = vision ]; then
    shift
    JSON=$HERE/setup/hosted-vision.json
    DIR=/d/asoft-android/tmp-vision-setup/kits/lockk68
elif [ "${1:-}" = ios16 ]; then
    shift
    JSON=$HERE/setup/hosted16.json
    DIR=/c/asoft-runs/native-speed/guests16k/kits
elif [ "${1:-}" = duo ]; then
    shift
    JSON=$HERE/setup/hosted-duo.json
    DIR=/d/asoft-duo/setup/kit-rel
else
    JSON=$HERE/setup/hosted27.json
    DIR=
fi
OUT=$HERE/app/src/debug/assets/hosted
pin() {
    python -I -c 'import json,sys; k=json.load(open(sys.argv[1]))[sys.argv[2]]; k=k.get("kit", k); print(k[sys.argv[3]])' "$JSON" "$1" "$2"
}
take() {
    local key=$1 src=$2 name=$3 want got
    # a .tar.gz is carried as NAME.asset: the build tools unpack an asset named .gz and drop the .gz (PhoneSetupHosted.assetName)
    case "$name" in *.gz) rm -f "$OUT/$name"; name=$name.asset ;; esac
    want=$(pin "$key" sha256)
    got=$(sha256sum "$src" | cut -d' ' -f1)
    if [ "$want" != "$got" ]; then
        echo "pull-hosted-kit: $src is $got, $(basename "$JSON") pins $want for $key" >&2
        exit 1
    fi
    mkdir -p "$OUT"
    cp "$src" "$OUT/$name"
    ls -l "$OUT/$name"
    echo "$got  $name"
}
KNAME=$(pin kernelKit url | sed 's#.*/##')
# (macOS, iOS 16 and watchOS: the helper kit has no url since 0.2.0, nothing of it is fetched, so only the kernel kit is taken;
# the first argument is still the helper kit's place and is ignored for them)
if python -I -c 'import json,sys; sys.exit(0 if "url" in json.load(open(sys.argv[1]))["kit"] else 1)' "$JSON"; then
    NAME=$(pin kit url | sed 's#.*/##')
    take kit "${1:-${DIR:-/d/asoft-android/tmp-hosted-setup/kit}/$NAME}" "$NAME"
fi
# (iOS 27's kernel kit is 92d16215 of asoft/g1-kernel-020-16k 7eca4a2 = 5570566 + 16 KiB VM pages and the cache file's kernel half, on the PC until it is uploaded;
#  the one before it, d277f452 of asoft/g1-kernel-020-anywait 5570566, is in /c/asoft-runs/catchup/rel020/kit)
if [ "$JSON" = "$HERE/setup/hosted7.json" ]; then
    DIR=/c/asoft-runs/native-speed/guests16k/kits
fi
take kernelKit "${2:-${DIR:-/c/asoft-runs/native-speed/rel16k}/$KNAME}" "$KNAME"
