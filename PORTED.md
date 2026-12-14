# Ported into guests-020 (app) and asoft/engine-020-all (engine)

Engine base: eda956b7 (asoft/engine-020-macos-ram-sigsafe). Result: fa0199a4 (WSL ios-emu, /root/wt/guests-engine-all, branch
asoft/engine-020-all), libxnuhost.so sha256 62b5359e7da02b99cec33e571de2b20df12ef3ae26141f842cb05d55868f1bff.

## Engine commits taken (source trees untouched)
- asoft/watch-engine 0d782fd: e382534 (ppi=), 0d782fd (breakpoint reason line)  [+ 9e87823 test_imageset, from asoft/ios16-engine]
- asoft/ios16-engine 9e19dd7: 2427360 (device/board of the image set), 9e87823, 6b5f91a (= watch 0d782fd, same change, taken once),
  aadbb39, 1f811ea, cf40b8b, 51155b5, 72ebd33, 420ba3a, e62f52a, 9e19dd7
- Change made while porting: the machine's model and board follow the manifest's device only for a Watch device (2427360 did it for
  every device; a macOS set says VirtualMac2,1 and must keep its machine).

## App commits taken (asoft ios16-app f3999b0, on watch-app 34b99c2), redone on the generalised code
HostedSystem WATCH/IOS16, HostedWatchPanel (now HostedGuestPanel + HostedHomeState), wake handling, tools/watch, tools/ios16,
HostedWatchTest, HostedIos16Test, HostedBeforeWatchTest (now HostedBeforeGuestsTest). Not taken: engine_watch/engine_16 pins,
libxnuhostwatch.so/libxnuhost16.so, pull-xnuhost-watch.sh/16.sh, the -PasoftDev=sixteen label (the base's label placeholder is
unchanged; dev application ids still work with -PasoftDev=NAME).

## Kernels (not part of this branch, recorded only)
asoft/ios16-hosted 137083a (0155, 0154); asoft/watch-hosted k6 adds 0162 (0f3d0a7).
