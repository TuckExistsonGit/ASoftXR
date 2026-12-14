# Building

- The engine for iOS 27 and macOS: `pull-xnuhost.sh` brings the engine (`libxnuhost.so`, built from
  OneiOS's sources with our changes) and its sound helper into `app/src/oneios`, and
  `pull-rooted-runtime.sh` the rooted mode's display, camera and network helpers; each file's SHA-256
  has to be the one `app/src/main/assets/hosted/runtime.json` records. One engine runs both systems.
- iOS 27's GPU plug-in (the boot add-on) into a debug build: `pull-gpuaddon.sh`.
- `pull-hosted-kit.sh` puts the setup's kits into a debug build, so its setup needs no download
  (`pull-hosted-kit.sh mac` for macOS's two); a release fetches them from the addresses
  `setup/hosted27.json` and `setup/hostedmac.json` pin. The rooted mode's ports are the data files
  in `ports/`.
- The setup's own tool: `bash tools/build-setup-native.sh` (in WSL, NDK r29, Rust 1.98) builds `tools/setup-native` with OneiOS's
  prelink and image crates and our patches (`tools/setup-native/patches`) into `app/src/oneios/jniLibs/arm64-v8a/libasoftsetup.so`
  and checks its SHA-256 against `app/src/main/assets/hosted/setup-tool.json` (the same sources give the same bytes, built twice
  in different folders). `... host` builds it for the PC and `... test` runs its tests. It runs the setups' kernel and seed jobs:
  there is no helper VM, no QEMU and no qemu-img in the build any more (0.2.0).
- The setup from Apple: `pull-setup.sh` copies the plans (`setup/*.json`) and the old job scripts into `app/src/main/assets/setup`.
  The scripts (`setup/phone/jobs`) are no longer run: their text is what `HostedSeedJob.recipe` hashes, so a set made by the old
  helper VM job stays current. `setup/phone/guests`, `setup/phone/mac` and `tools/setup-native/tests` hold the Python the tool
  was proven against (`compare-hook.sh`, `compare-guests.sh`).
- The app: `./gradlew assembleDebug` (Android Studio's JDK, SDK 36, NDK 29). A release build is
  signed when `~/.android/asoft-ios-release.properties` (or `$ASOFT_SIGNING`) names a key.
- Tests and measurements on a phone over adb: `dev/` (`dev/test-*.sh`; input goes to the phone only
  while the app is on top and the phone is unlocked).
