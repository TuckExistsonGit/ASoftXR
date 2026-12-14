# Changes by version

What changed in each release since 0.1.8, as the README said it before it was shortened. The newest is
first; the 0.1.x entries below it are in the order they came.

New in 0.2.0: **ASoftware is an Android app that runs iOS 27 and macOS on the phone itself, and no system
runs in QEMU any more.** Every system now runs as a program of the app on Android's own Linux kernel,
on the phone's own CPU and GPU: without root inside the app, or with root taking the screen over. iOS 26
is dropped entirely, and it was not replaced by another version. A system of 0.1.x (iOS 16, iOS 26 or
watchOS) cannot be opened by 0.2.0 and nothing is moved over: the app shows a notice to delete it, and
the systems 0.2.0 has are set up fresh from Apple's files on the phone. Take out your photos and files
before you update ([Updating from 0.1.x](systems.md#updating-from-01x)).

- **macOS 27.2.1 (26B131)** is new: it is set up on the phone from Apple's own restore file (Set up asks
  for the Mac's account name and password first), runs with and without root, and has a screen
  keyboard with the Mac's keys, a hardware keyboard and mouse that Android sees, and in the rooted mode
  a trackpad mode (a tap clicks, two fingers scroll) and Bluetooth. The desktop starts with the Sequoia
  wallpaper. **Remove macOS from this phone** deletes it in one go. It has run on a Galaxy S25 Ultra only.
- **One engine** runs iOS 27 and macOS (OneiOS's xnuhost with our changes), and the phone check is the same
  for both: an Adreno GPU, the engine's own check of the CPU and of the GPU driver's memory import, memory
  as a note. Android's limit on an app's child processes counts for both (macOS runs as about 500).
- **iOS 27 on phones without pointer authentication (PAC).** Older CPUs have none. The engine makes iOS's
  code plain when it loads it, with a code map that the app checks against the set it installed; an old
  GPU driver that refuses the guest's memory is handled by an import thread of the engine.
- **More Adreno GPUs**: the Turnip the app brings knows the Adreno 710, 720 and 825 (#1056). iOS 27's GPU
  plug-in is the new stack's (metal2vulkan d3a4b9270, with an icon cache and a list of services that start
  only when asked for), and chronod no longer aborts on an early display query.
- **Smoother frames**: two switches in iOS 27's menu, **Frame pacing** and **Lock to the panel's refresh**,
  both off until you turn them on.
<!-- 0.2.0-PENDING ram-bridge -->
- **A memory bridge** in the engine lets iOS give memory back to Android when the phone is short. The merged
  engine's pin says its host tests passed and that it has not run on a phone yet.
<!-- /0.2.0-PENDING -->
- **The new home**: one stage per system, one state line, one button, details in a sheet; a first run
  with a robot and a phone check; setup as a ring; the name is **ASoftware** everywhere, with a new icon,
  boot screens and notification mark; the rooted pages restyled the same way.
- The rooted mode's ports may name a Bluetooth service as `aidl` or `auto`; the Galaxy S25 Ultra's port
  names `aidl`.
- Crash reports hide `/Users/NAME` also without a path behind it.
<!-- 0.2.0-PENDING watchos -->
- **watchOS 27.2** runs as a program of the app like the others, set up on the phone from Apple's own
  file.
<!-- /0.2.0-PENDING -->
<!-- 0.2.0-PENDING ios16 -->
- **iOS 16.7.16** runs as a program of the app like the others, set up on the phone from Apple's own
  file.
<!-- /0.2.0-PENDING -->

New in 0.1.8: **iOS 27 runs natively**, on the phone's own CPU and GPU with no QEMU and no CPU translation:
without root as an app, or with root taking the whole phone over. It is experimental and has run on a
Galaxy S25 Ultra only ([more](systems.md#ios-27-experimental)).

0.1.9 fixes its start without root: in 0.1.8 iOS 27's kernel panicked a few minutes after Start on
phones other than ours ("no task process or thread").

0.1.9.1 fixes the next start after Android closed the app under iOS 27 ("data is in use by another
xnuhost"), carries the rooted-mode port for the Galaxy S23 Ultra, lets a rooted phone without a port
try the mode, adds ways to remove iOS 27 and the rooted copy from the phone, and draws iOS 27 for the
phone's own screen, with a Display page for the screen size and the UI size (by itsAllexB).
