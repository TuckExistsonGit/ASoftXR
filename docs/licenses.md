# Licenses

The app's code: MIT (../LICENSE). The APK also carries:

<!-- 0.2.0-PENDING qemu-out -->
- QEMU 11.1 (GPL v2): source at https://github.com/alpersamur3/qemu-sptm, branches `asoft-android`
  and `asoft-android-ios16`. In 0.2.0 no system runs in it; it is in the APK only for as long as the setup's
  helper VM runs on it. Cut this item when the branch `qemu-out-020` takes QEMU out of the APK.
<!-- /0.2.0-PENDING -->
- metal2vulkan (GPL v2 or later, or LGPL v3 or later): its patches are in iOS 27's GPU plug-in (see
  CREDITS.md); sources at https://github.com/alpersamur3/metal2vulkan, branch `asoft-android`.
<!-- 0.2.0-PENDING qemu-out -->
- reims-vgpu (GPL v2 or later, or LGPL v3 or later): https://github.com/alpersamur3/reims-vgpu, branch
  `asoft-android`. It was linked into the QEMU of iOS 26 and watchOS (0.1.x).
<!-- /0.2.0-PENDING -->
- Mesa's Turnip Vulkan driver (MIT) and the Khronos Vulkan loader (Apache 2.0).
- For the setup from Apple: the helper VM (from the Windows installer, `installer/helper` in
  [asoft-ios](https://github.com/alpersamur3/asoft-ios)): Linux 6.12 (GPL v2; kernel.org's
  6.12.114 with `installer/helper/kernel.config`, and for the phone's engine also
  `setup/helper-kernel16k.config` here), Ubuntu 24.04 arm64 packages under their own licenses
  (sources at https://launchpad.net/ubuntu), and apfs-fuse (GPL v2,
  https://github.com/sgan81/apfs-fuse).
<!-- 0.2.0-PENDING qemu-out -->
- Our XNU kernel for iOS 16 (Apple Public Source License 2.0; built from Apple's XNU with the patches in
  [asoft-ios](https://github.com/alpersamur3/asoft-ios) `xnu/`): still in the APK as of this text, from
  0.1.x; cut this item when it is taken out.
- Termux packages QEMU links (GLib, GnuTLS, Nettle, libslirp, pixman, zstd and others, under
  their own licenses): sources at https://github.com/termux/termux-packages.
<!-- /0.2.0-PENDING -->
- The engine of iOS 27 and macOS (xnuhost, built with our changes) and its sound, display, camera and network helpers,
  from OneiOS (https://github.com/akshaynexus/OneiOS): MIT License, Copyright (c) 2026 akshaynexus and
  OneiOS contributors (its `LICENSE`, here `licenses/OneiOS-MIT.txt`; the notice is also at the end of
  CREDITS.md, which the app shows as its Credits page). A few of its files are BSD-2-Clause-Patent by
  their own SPDX headers. Without root only the engine and the sound helper run. The kits and the
  boot add-on the setups download are built from the same tree and the projects CREDITS.md names for iOS 27 and macOS.
  Our copy of that tree is https://github.com/alpersamur3/asoft-hosted: the engine's source, and the patches
  the kernel in the kernel kit is built with (Apple's XNU, Apple Public Source License 2.0).
- In that boot add-on, the App Store's signing service: sapd (OneiOS's port of
  [ipatool](https://github.com/majd/ipatool)'s SAP code, both MIT; its Rust crates under their own
  licenses) with [Unicorn](https://github.com/unicorn-engine/unicorn) 2.1.4 linked in (GPL v2: the
  complete source of that program is in https://github.com/alpersamur3/asoft-hosted, `sapd/`), and two
  hook libraries from [hakios-xnu-kernel](https://github.com/oosexgang/hakios-xnu-kernel) with our
  changes (MIT). The four Apple files sapd needs are never shipped: sapd fetches them from Apple on
  the phone.
- Conscrypt (Apache 2.0, https://github.com/google/conscrypt): TLS 1.3 for the pairing with Wireless
  debugging. The adb client itself (`Adb*.java`, `Spake2.java`) is the app's own, written after
  AOSP's adb (Apache 2.0); SPAKE2's two points are BoringSSL's.

The projects this is built on and the people whose reports, tests and patches shaped it are in
[CREDITS.md](../CREDITS.md).
