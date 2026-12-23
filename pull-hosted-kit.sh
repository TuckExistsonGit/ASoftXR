#!/bin/bash
# The hosted XNU setup's two kits into a debug build's assets (app/src/debug/assets/hosted):
#   bash pull-hosted-kit.sh [path of hosted27-kit-24A446.tar] [path of hosted27-kernel-kit-24A446.tar]
#   bash pull-hosted-kit.sh mac [path of hostedmac-kit-26B131.tar] [path of hostedmac-kernel-kit-26B131.tar]
#   bash pull-hosted-kit.sh vision [ignored] [kernel kit tar]   visionOS's (setup/hosted-vision.json) kernel kit (default folder:
#                                       tmp-vision-setup/kits/split; its helper kit is the hook's pins alone and is never fetched; its GPU plug-in is
#                                       another file: pull-gpuaddonvision.sh)
#   bash pull-hosted-kit.sh watch|ios16 [helper kit tar] [kernel kit tar]   watchOS's (setup/hosted-watch.json) and iOS 16's (setup/hosted16.json)
#                                       two kits, made by tools/guests-setup/mk_guest_kits.py (default folder: tmp-guests-setup/kits/out)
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
    DIR=/d/asoft-android/tmp-macos-setup/kits/out
elif [ "${1:-}" = watch ]; then
    shift
    JSON=$HERE/setup/hosted-watch.json
    DIR=/d/asoft-android/tmp-guests-setup/kits/out
elif [ "${1:-}" = vision ]; then
    shift
    JSON=$HERE/setup/hosted-vision.json
    DIR=/d/asoft-android/tmp-vision-setup/kits/split
elif [ "${1:-}" = ios16 ]; then
    shift
    JSON=$HERE/setup/hosted16.json
    DIR=/d/asoft-android/tmp-guests-setup/kits/out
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
# (iOS 27's kernel kit is the G1 kit d277f452 of asoft/g1-kernel-020-anywait 5570566 = 593d3f8 + the GPU channel's wait for any fence, on the PC until it is uploaded;
#  the one before it, 581aedc2, is in /c/asoft-runs/g1-020/kit-020)
take kernelKit "${2:-${DIR:-/c/asoft-runs/catchup/rel020/kit}/$KNAME}" "$KNAME"
