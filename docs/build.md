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
- The setup from Apple: `pull-setup.sh` copies the helper VM (a small arm64 Linux: `Image.gz`,
  `initrd.gz`, built with `setup/helper-kernel16k.config`) and the phone's own setup jobs
  (`setup/phone`) into `app/src/main/assets`.
<!-- 0.2.0-PENDING qemu-out -->
- `pull-setup.sh` and `pull-libs26.sh` still carry the 0.1.x iOS 16 kernel and the iOS 26 and watchOS step
  bodies and libraries; they go with the QEMU work.
- The helper VM still runs on the QEMU the app carries: `pull-libs.sh` copies it (as `libqemu.so`; no qemu-img any more) and its Termux libraries into `app/src/main/jniLibs`. Rewrite or cut this item
  when the branch `qemu-out-020` lands: it says what is left of QEMU in the build.
<!-- /0.2.0-PENDING -->
- The app: `./gradlew assembleDebug` (Android Studio's JDK, SDK 36, NDK 29). A release build is
  signed when `~/.android/asoft-ios-release.properties` (or `$ASOFT_SIGNING`) names a key.
- Tests and measurements on a phone over adb: `dev/` (`dev/test-*.sh`; input goes to the phone only
  while the app is on top and the phone is unlocked).
