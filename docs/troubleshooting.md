# If something goes wrong

1. Read the message: the app says why it stopped, and for most stops what to do.
2. Send the log: on the home screen, **Settings > Logs > App log > Share as a file**, and attach it to
   an [issue](https://github.com/alpersamur3/asoft-ios-android/issues). When the app offers a report
   after a stop, **Report on GitHub** opens an issue with everything filled in. The app sends nothing
   by itself.
3. The open problems most reports are about:
   - [#16](https://github.com/alpersamur3/asoft-ios-android/issues/16): iOS 26's DataMigration never finishes on some phones (a new setup leaves it out since 0.1.8).
   - [#92](https://github.com/alpersamur3/asoft-ios-android/issues/92): some phones restart during iOS 26's second boot.
   - [#51](https://github.com/alpersamur3/asoft-ios-android/issues/51): Mali GPUs.
   - [#22](https://github.com/alpersamur3/asoft-ios-android/issues/22): Exynos phones with Xclipse GPUs.

Test builds for specific problems appear as pre-releases on the
[Releases](https://github.com/alpersamur3/asoft-ios-android/releases) page.
