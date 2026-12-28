# Install in detail

## Install

1. Download `ASoftware-iOS-Android-<version>.apk` from
   [Releases](https://github.com/alpersamur3/asoft-ios-android/releases/latest) and install it. Android
   asks once to allow installs from your browser or file manager.
2. Open the app, pick a system and tap **Set up**. macOS asks first for the name and password of its
   account, iOS 7 for the key of Apple's file (**Find the key** opens the page it is on).
3. Leave the phone on its charger and on Wi-Fi, with the app open. If it waits for you, tap **Resume**:
   what is done stays done.
4. When it is done, tap the system on the home screen to start it.

How long it takes depends on the phone. On a Galaxy S25 Ultra iOS 27 took 39 minutes, 33 of them its
download. macOS downloads about 14 GB and needs about 25 GB free at the start; no time was measured
for it.

## Updating from 0.1.x

Version 0.2.0 has no QEMU, and iOS 26 is gone. iOS 16, iOS 26 and watchOS of 0.1.x cannot be opened
by 0.2.0, and nothing is moved over.

1. Before you update, start the old iOS 16, iOS 26 or watchOS and take out the photos and files you
   want.
2. Update the app. It shows a notice to delete the old systems; the space they held comes back.
3. Set up the systems you want from Apple's files, as above.

iOS 27 from 0.1.x keeps its data; its card may say **Update needed**, which remakes only its kernel.

## While it installs

These are the things that stop most setups, from the reports we get:

- **Android closes the app.** Some phones (Xiaomi, OPPO, realme, vivo, Tecno, Samsung's sleeping
  apps) end long-running apps. Lock ASoftware in the recent apps (hold its card, tap the lock), set
  its battery use to *No restrictions*, and do not press *Clear all*. When Android closes it for low
  memory, the next try of that step uses less memory.
- **Not enough room.** The app checks before each step and says how much is missing.
- **The battery.** Below 15 % and not on the charger, the setup waits for the charger.
- **Heat.** When Android reports the phone's heat as *severe* or worse, the setup pauses until Android
  says it has cooled down. Some phones report *severe* while only warm on the charger: *Pause setup
  when hot* in the app's settings turns this wait off.
- **Android's limit on child processes.** Without root the system runs as many small processes of the
  app, and Android 12 and later end an app's child processes past a limit of 32. The app starts the
  system only once the limit is lifted (*Disable child process restrictions* in Developer options on
  Android 14 and later); the Start question shows the way for each Android version.

The file a setup is made from is Apple's own restore file, downloaded on the phone. Neither this
repository nor the app holds any Apple file.
