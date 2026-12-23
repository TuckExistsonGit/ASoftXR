# The iPhone Duo's Data seed: the definition of the job for the recipe (HostedSeedJob.recipe), never run as a script. There was no
# helper VM job for this system: the setup's native tool makes the seed with iOS 27's ported hook (tools/setup-native, seed-hook) and
# these arguments. A change to what the tool makes for the Duo must change this text, so that a set made before it is known as older.
asoft-setup seed-hook --tag hostedduo --build {BUILD} --version 27.3 --epoch {EPOCH} --entries {ENTRIES} --scale {SCALE} \
    --roottweak-args="{ROOTTWEAK_ARGS}" --commit "{COMMIT}" --device-name "ASoftware iPhone" --host-name ASoftware-iPhone
