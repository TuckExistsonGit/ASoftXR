# Changes by version

What changed in each release since 0.1.8, as the README said it before it was shortened.

New in 0.1.8: **iOS 27 runs natively**, on the phone's own CPU and GPU with no QEMU and no CPU translation:
without root as an app, or with root taking the whole phone over. It is experimental and has run on a
Galaxy S25 Ultra only ([more below](#ios-27-native-experimental)).

0.1.9 fixes its start without root: in 0.1.8 iOS 27's kernel panicked a few minutes after Start on
phones other than ours ("no task process or thread").

0.1.9.1 fixes the next start after Android closed the app under iOS 27 ("data is in use by another
xnuhost"), carries the rooted-mode port for the Galaxy S23 Ultra, lets a rooted phone without a port
try the mode, adds ways to remove iOS 27 and the rooted copy from the phone, and draws iOS 27 for the
phone's own screen, with a Display page for the screen size and the UI size (by itsAllexB).
