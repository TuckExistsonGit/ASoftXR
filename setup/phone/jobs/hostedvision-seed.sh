# The visionOS seed job's definition, for its recipe (HostedSeedJob.recipe). This file is not run: the job is the setup's own
# tool, `asoft-setup seed-hook --kind visionos` (tools/setup-native), on the OS volume of os.img:
#   1. tree-copy of /private/var (ENTRIES entries)
#   2. the hook image-hook-visionos (setup/phone/guests), ported: onboarding off, the camera plug-in of UXM denied, no scene
#      watchdogs, no DataMigration, /private/var/keybags
#   3. seed-pack, then the six synthetic rooms of Apple's visionOS 27.2 Simulator Runtime (setup/vision-rooms.json) and the
#      feature flag (setup/phone/vision/seed-extra) behind the seed's members (seedrooms.rs)
#   4. identity.adt of the N301 device tree, as the virtual headset V201
# A change to what the job makes must change this text (or the rooms recipe), so that the recipe's hash changes with it.
BUILD={BUILD}
VERSION={VERSION}
EPOCH={EPOCH}
SCALE={SCALE}
ENTRIES={ENTRIES}
COMMIT={COMMIT}
DIRTY={DIRTY}
