<p align="center">
  <img src="docs/readme/banner.png" alt="ASoftware: iOS and macOS on your Android phone. Apple's real kernel, on this phone's own chip." width="100%">
</p>

# iOS and macOS on your Android phone

Apple's real kernel runs on the phone's own CPU, so iOS behaves like iOS, from the lock screen to the side button. <!-- VERIFY macOS: that this sentence (design brief, notes/rebrand/DESIGN.md) is true for macOS in the rebrand release; this worktree has no macOS facts -->

ASoftware is an Android app that runs iOS 27 and macOS on the phone itself. iOS 26, iOS 16 and watchOS run in it too. It is a research preview: some systems are slow next to a real iPhone, a setup can take hours, and some phones hit problems that are not solved yet. The app and this repository contain no Apple files. The app downloads iOS from Apple's servers on the phone and builds it there. No PC is needed. <!-- VERIFY macOS: that macOS also downloads from Apple on the phone and that no PC is needed for it -->

<!-- TODO: demo video or GIF of a start: docs/readme/start.gif (shown here when it exists) -->

<p align="center">
  <a href="https://github.com/alpersamur3/asoft-ios-android/releases/latest"><b>Download the app</b></a>
  &nbsp;·&nbsp; <a href="DEVICES.md">Tested phones</a>
  &nbsp;·&nbsp; <a href="docs/troubleshooting.md">If something goes wrong</a>
  &nbsp;·&nbsp; <a href="https://github.com/alpersamur3/asoft-ios">Windows version</a>
</p>

## Will it run on my phone?

- **iOS 27 and macOS:** a Snapdragon phone with an Adreno GPU (Linux kernel 5.10 or newer). 12 GB of RAM is what iOS 27 was run with. <!-- VERIFY macOS: the phone requirements for macOS (GPU, kernel, RAM) -->
- **iOS 26 and watchOS:** a phone whose GPU passes the app's check, which today means most Snapdragon phones (Adreno).
- **iOS 16:** most 64-bit phones with Android 10 or newer. No GPU needed.
- A normal phone is enough: no root, no unlocked bootloader, no Termux and no PC. (Root is optional for iOS 27 and needs a port for your phone model.)
- The app checks your phone before it downloads anything. A setup needs 20 to 48 GB free while it installs, depending on the system.

[DEVICES.md](DEVICES.md) lists the phones people have run it on, with what they saw. The [full table](docs/requirements.md) has RAM, free space and GPU details.

## Install

1. Download `ASoftware-iOS-Android-<version>.apk` (about 112 MB) from [Releases](https://github.com/alpersamur3/asoft-ios-android/releases/latest) and install it. Android asks once to allow installs from your browser or file manager.
2. Open the app and pick a system: tap **Set up** on it. <!-- VERIFY macOS: where macOS is picked and set up in the rebrand app, and its download size and time -->
3. Leave the phone on its charger and on Wi-Fi, with the app open. If it waits for you, tap **Resume**: what is done stays done. When it is done, tap the system on the home screen to start it.

More: [install in detail](docs/install.md) (how long it takes, what stops a setup), [using it](docs/using.md).

## What works today

**Works**
- iOS 27, without root: touch, iOS's keyboard, the side button and the volume keys, sound, and the network through the phone's own connection. It is experimental.
- iOS 16: full screen, touch, iOS's own keyboard, Safari with HTTPS pages.
- iOS 26: home screen, apps, touch, keyboard, Liquid Glass.
- watchOS: a Series 9 in a drawn watch, on the phone's GPU.
- Saves for iOS 16, iOS 26 and watchOS: closing the app keeps iOS as it is.
- macOS: <!-- VERIFY macOS: write what works on the S25 Ultra and on other phones; nothing about macOS is stated in this worktree -->

**Partly**
- iOS 27 with root (it takes the whole phone over, and Android's framework stops while it runs): on the Galaxy S25 Ultra the display, touch, 3D graphics, calls, SMS and mobile data work, sound partly. Other phones need a port. [Details](docs/rooted-mode.md).
- The App Store in iOS 27 can be browsed without an Apple ID.
- Speed: iOS 16, iOS 26 and watchOS are slow next to a real iPhone. iOS 26 is slow for about 15 minutes after a boot.

**Not yet**
- Apple ID sign-in, App Store downloads and purchases.
- The camera and the mobile network in iOS 27 without root.
- Sound in iOS 16, iOS 26 and watchOS, and GPU acceleration on iOS 16.
- iOS 26 and watchOS on Mali, Xclipse and PowerVR GPUs (iOS 16 runs on them).

[What each system does](docs/systems.md), in detail.

## Other systems

- **iOS 26** (preview): iOS 26.6.2 in Apple's research VM, drawing on the phone's GPU. Needs a GPU that passes the app's check.
- **iOS 16**: iOS 16.7, in QEMU. Runs on most 64-bit phones, and a quick save comes back in about 10 s.
- **watchOS** (preview): watchOS 27.2 as an Apple Watch Series 9, with its own disk and saves.

## More

- [Windows version](https://github.com/alpersamur3/asoft-ios) and [setting it up from a PC](docs/install.md#setting-it-up-from-a-pc)
- How it works: [the setup and the engines](docs/how-it-works.md), [the rooted mode](docs/rooted-mode.md)
- If something goes wrong: [troubleshooting](docs/troubleshooting.md)
- [Changes by version](docs/changes.md) · [Building the app](docs/build.md)
- [Credits](CREDITS.md): the projects this is built on and the people who helped
- [Licenses](#licenses)

## Licenses

The app's code is MIT ([LICENSE](LICENSE)). The APK also carries other projects' code under their own licenses (QEMU, Mesa's Turnip, OneiOS's engine and more): the full list, with where each source is, is in [docs/licenses.md](docs/licenses.md). Who built what this stands on is in [CREDITS.md](CREDITS.md).

Not affiliated with Apple Inc. Apple, iOS, macOS and watchOS are trademarks of Apple Inc. Android is a trademark of Google LLC.
The Android robot is reproduced or modified from work created and shared by Google and used according to terms described in the Creative Commons 3.0 Attribution License.
