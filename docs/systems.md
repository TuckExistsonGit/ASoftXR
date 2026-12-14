# What each system does

## iOS 16

iOS 16.7 (20H392): full screen, touch, iOS's own keyboard, Safari with HTTPS pages. A quick save
comes back in about 10 s instead of a boot of 2 to 4 minutes; named saves are about 3 GB each. Turn
off shuts iOS down without a save, and Go back returns to the last quick save until the next Save and
close replaces it. The side bar's pin is Android's screen pinning: the phone's edge swipes stay in iOS.

## iOS 26 (preview)

iOS 26.6.2 in Apple's research VM (vphone600), drawing on the phone's GPU: Metal is translated to
Vulkan (reims-vgpu, metal2vulkan). Home screen, apps, touch, keyboard, Liquid Glass; quick boot and
saves as for iOS 16. It boots in about 3 minutes and is slow for about 15 minutes after a boot; the
app saves by itself once iOS has settled. The screen is 2x by default (faster); 3x (sharp) is in its
menu on the home screen.

## watchOS (preview)

watchOS 27.2 as an Apple Watch Series 9, on the phone's GPU like iOS 26, in a drawn watch: tap the
crown to press it, drag it to turn it; the side button is under it. Its own disk and saves. The first
start boots in 5 to 7 minutes; a save comes back in about 5 s.

## iOS 27 (native, experimental)

iOS 27.0.1 (24A446, as an iPhone18,2), and not in QEMU: iOS's kernel runs as a program on Android's
own Linux kernel and iOS's processes run directly on the phone's CPU and GPU
([How it works](how-it-works.md)). It has run on a Galaxy S25 Ultra only. Both modes use the same
image set and the same data, so what you did in one is there in the other.

*Native* here means that iOS's own code, its kernel included, runs on the phone's CPU untranslated.
It is not bare metal: iOS's kernel is a program on Android's Linux, and the engine stands in for the
hardware around it (the timer, the interrupt controller and the devices).

- **Without root**, from the *Native* card on the home screen: touch, iOS's keyboard, the side button
  and the volume keys, sound, and the network through the phone's own connection. A new iPhone gets
  32 GB of storage unless you choose another size (16 to 256 GB) before its first start, and the phone
  holds only what iOS really uses. Not there: the camera and the mobile network. iOS 27 runs as
  about 250 small processes of the app, and Android 12 and later end an app's child processes past
  a limit of 32, so the app starts it only once that limit is lifted (*Disable child process
  restrictions* in Developer options on Android 14 and later; the Start question shows the way for
  each Android version).

- In both modes the App Store can be browsed without an Apple ID: its Games, Apps and Search pages
  load, their requests signed on the phone. Apple ID sign-in, downloads and purchases do not work.

- With root, iOS 27 takes the whole phone over: see [the rooted mode](rooted-mode.md).
