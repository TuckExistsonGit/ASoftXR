# Building

- iOS 16's QEMU and `qemu-img`: [qemu-sptm](https://github.com/alpersamur3/qemu-sptm), branch
  `asoft-android-ios16`, built in Termux on the phone (`-D__TERMUX__ -O2 -fno-emulated-tls`).
  `pull-libs.sh` copies them (as `libqemu.so`, `libqemuimg.so`) and their Termux libraries into
  `app/src/main/jniLibs`.
- iOS 26's QEMU (`libqemu26.so`): branch `asoft-android` with reims-vgpu and metal2vulkan linked in,
  built with the NDK; Turnip and the Vulkan loader beside it. `pull-libs26.sh` puts them in
  `app/src/main/jniLibs26`.
- The setup from Apple: `pull-setup.sh [ASOFT_IOS_CHECKOUT]` copies the helper VM (`Image.gz`,
  `initrd.gz`; `Image16k.gz` from `$KERNEL16K`, built with `setup/helper-kernel16k.config`), the
  iOS 16 kernel, the tools that make `payload.bin` and `asoft-setup.json` (the member and step list
  the installers share), and for iOS 26 and watchOS the Windows installers' Linux step bodies and
  scripts (`ios26/`, `watchos/` there) with this repository's `setup/phone` jobs, into
  `app/src/main/assets`.
- iOS 27: `pull-xnuhost.sh` brings the engine (`libxnuhost.so`, built from OneiOS's sources with our
  changes) and its sound helper into `app/src/oneios`, and `pull-rooted-runtime.sh` the rooted
  mode's display, camera and network helpers; each file's SHA-256 has to be the one
  `app/src/main/assets/hosted/runtime.json` records. `pull-hosted-kit.sh` puts the two kits into a
  debug build, so its setup needs no download; a release fetches them from the addresses
  `setup/hosted27.json` pins. The rooted mode's ports are the data files in `ports/`.
- The app: `./gradlew assembleDebug` (Android Studio's JDK, SDK 36, NDK 29). A release build is
  signed when `~/.android/asoft-ios-release.properties` (or `$ASOFT_SIGNING`) names a key.
- Tests and measurements on a phone over adb: `dev/` (`dev/test-*.sh`; input goes to the phone only
  while the app is on top and the phone is unlocked).
