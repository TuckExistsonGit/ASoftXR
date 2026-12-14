# The rooted mode (iOS 27 with root)

Moved here from the README's iOS 27 section. The other iOS 27 notes are in [systems.md](systems.md).

- **With root**, iOS runs on the phone's own kernel and takes the phone over. Android's framework
  stops while it runs, so there are no calls, SMS, alarms or notifications from Android, emergency
  calls included. Holding both volume keys for 3 seconds brings Android back; if it cannot come back
  in place, the phone restarts. On the Galaxy S25 Ultra the display, touch, 3D graphics, calls, SMS
  (with its banner and sound) and mobile data work, sound partly, the camera does not, and Wi-Fi was
  not tried. Settings > Cellular shows every app's switch greyed and off there, although apps use the
  mobile network.
- The rooted mode needs a port, a data file that names one phone model's panel, touch, clocks and
  heat limits ([ports/](../ports/README.md)). The Galaxy S25 Ultra's is the one that was run; the Galaxy
  S23 Ultra's was run once by its owner (it boots, but is laggy: its port says what was seen); the
  Galaxy S24 Ultra, S25 and S26 Ultra have ports made from other people's records that nobody has run
  here; the Nothing Phone (3a) Pro's was read on a phone without root and has not been run in this mode.
  On any other rooted phone, **Request a port for this phone** shows the phone's own facts and sends
  them, the way you choose, as a pull request under [ports/requests/](../ports/requests/README.md) or as
  an issue.
