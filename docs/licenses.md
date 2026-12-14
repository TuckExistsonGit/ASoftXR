# Licenses

The app's code: MIT (../LICENSE). The APK also carries:

- metal2vulkan (GPL v2 or later, or LGPL v3 or later): its patches are in iOS 27's GPU plug-in (see
  CREDITS.md); sources at https://github.com/alpersamur3/metal2vulkan, branch `asoft-android`.
- Mesa's Turnip Vulkan driver (MIT) and the Khronos Vulkan loader (Apache 2.0).
- For the setup from Apple: the setup's own tool (`tools/setup-native`, MIT) built with OneiOS's prelink and image crates (MIT, its
  `LICENSE`) and the Rust crates they use, each under its own license (MIT, Apache 2.0 or both; `Cargo.lock` of OneiOS's
  `tools/oneios-tool` lists them), and four patches of ours and of the macOS session's tree to those crates
  (`tools/setup-native/patches`, each header names its source). The device-tree, property-list, tar and APFS code in it is ours or
  OneiOS's; nothing of Apple's is in it. It replaces the helper VM (Linux, Ubuntu packages, apfs-fuse, QEMU), which is not in the APK any more.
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
