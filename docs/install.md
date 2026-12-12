# Install in detail

## Install

1. Download `ASoftware-iOS-Android-<version>.apk` (about 112 MB) from
   [Releases](https://github.com/alpersamur3/asoft-ios-android/releases/latest) and install it. Android
   asks once to allow installs from your browser or file manager.
2. Open the app, tap **Set up**, and start iOS 16, iOS 26, watchOS or iOS 27.
3. Leave the phone on its charger and on Wi-Fi, with the app open. If it waits for you, tap **Resume**:
   what is done stays done.
4. When it is done, tap the system on the home screen to start it.

How long it takes depends on the phone. On a Galaxy S25 Ultra, iOS 16 takes about 1.5 hours from
Apple, watchOS about an hour and iOS 26 a few hours; iOS 27 took 39 minutes, 33 of them its download.
On reporters' phones iOS 16 alone has taken from about an hour to more than 16 hours.

## While it installs

These are the things that stop most setups, from the reports we get:

- **Android closes the app.** Some phones (Xiaomi, OPPO, realme, vivo, Tecno, Samsung's sleeping
  apps) end long-running apps. Lock ASoftware in the recent apps (hold its card, tap the lock), set
  its battery use to *No restrictions*, and do not press *Clear all*. When Android closes it for low
  memory, the next try of that step uses less memory.
- **Not enough room.** The numbers in the table are what the build needs at its biggest moment. The
  app checks before each step and says how much is missing.
- **The battery.** Below 15 % and not on the charger, the setup waits for the charger.
- **Heat.** When Android reports the phone's heat as *severe* or worse, the setup pauses until Android
  says it has cooled down. Some phones report *severe* while only warm on the charger: *Pause setup
  when hot* in the app's settings turns this wait off.
- **iOS 26's second boot.** A new setup leaves out DataMigration, the step of that boot in which setups
  stalled for hours on some phones ([#16](https://github.com/alpersamur3/asoft-ios-android/issues/16));
  why it stalls is still not known. The box is *Leave out DataMigration* in Set up > iOS 26, on by
  default, and a setup begun on an older version gets the change at Resume (not run on a phone yet).
  With the box off, DataMigration takes about an hour on a fast phone, the minutes in the text are the
  real progress, and the app ends the wait two hours into a stall.

## Setting it up from a PC

1. On a Windows PC, install [ASoftware iOS](https://github.com/alpersamur3/asoft-ios) with iOS 16.
2. Install this app on the phone (iOS 16 needs about 6.5 GB, and 4 GB more for a save).
3. On the PC, run `Send-ToPhone.cmd` from the ASoftware iOS folder. It packs that iOS into
   `ASoftware-iOS16.asoft` (about 6.5 GB) and, with the phone on USB and USB debugging on, sends it
   to the app. Otherwise copy the file to the phone.
4. In the app: Set up > From your PC > Choose file… (or Import, when the file is already there), then
   Start iOS 16.

The file is made on your PC from what the Windows installer downloaded from Apple. Neither this
repository nor the app holds any Apple file. Do not share the file.
