#!/bin/bash
# pull-setup.sh: what the setup from Apple (PhoneSetup, PhoneSetupHosted) carries, into app/src/main/assets/setup (gitignored):
#   asoft-setup.json                    the list the PC installers share (Apple's key service and the key list, SetupHost)
#   hosted27.json hostedmac.json hosted16.json hosted7.json hosted-watch.json hosted-duo.json   each system's plan: the pins of its fetch, kits and results
#   phone/jobs/*.sh                     the seed and kernel job scripts. They are NOT run any more (the jobs run in the native tool,
#                                       tools/setup-native): their text is the recipe definition (HostedSeedJob.recipe), so a set
#                                       made by the old helper VM job stays as current as one made by the tool
# No helper VM, no kernels, no step bodies of the old installers: since 0.2.0 nothing of QEMU is in the APK.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
a=$here/app/src/main/assets
rm -rf "$a/setup" "$a/helper" "$a/xnu"
mkdir -p "$a/setup/phone/jobs"
cp "$here"/setup/asoft-setup.json "$here"/setup/hosted27.json "$here"/setup/hostedmac.json "$here"/setup/hosted16.json "$here"/setup/hosted7.json "$here"/setup/hosted-watch.json "$here"/setup/hosted-duo.json \
    "$here"/setup/hosted-vision.json "$here"/setup/vision-rooms.json "$a/setup/"
cp "$here"/setup/phone/jobs/*.sh "$a/setup/phone/jobs/"
# visionOS: the certificate its rooms are asked through, and the one file that goes into the seed beside them
mkdir -p "$a/setup/phone/vision"
cp -r "$here"/setup/phone/vision/apple-root-ca.pem "$here"/setup/phone/vision/seed-extra "$a/setup/phone/vision/"
sha256sum "$a"/setup/*.json
echo "recipe scripts: $(ls "$a"/setup/phone/jobs | wc -l)"
