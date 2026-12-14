#![allow(dead_code)]
//! Generated from userland/roottweak/tweaks.py (tools/setup-native/gen-rt-texts.py): the long texts of the report and the boot contract,
//! as the Python source has them, so that the port cannot differ from them by a typo.

pub const LAUNCHD_JOBS_1: &str = r#"disabled by --disable although the policy keeps it: "#;
pub const LAUNCHD_JOBS_2: &str = r#"none of the disabled jobs is marked DisableAllowed = false"#;
pub const LAUNCHD_JOBS_3: &str = r#"the kernel writes the same override before launchd starts (launch_policy.disable_jobs), for a Data volume whose file owners it cannot trust"#;
pub const LAUNCHD_JOBS_4: &str = r#"the Data seed; the first start's unpack sets the owner"#;
pub const LAUNCHD_JOBS_5: &str = r#"once per boot, after the boot task finish-demo-restore, only when uid 0 owns the file and neither group nor others can write it; a job in it is not spawned and its Mach services are not registered (roottweak boot-check shows it from launchd.log)"#;
pub const LAUNCHD_CRASH_POLICY_1: &str = r#"sealed root: _PanicOnCrash and RecoverOnCrash stay as Apple set them; three crashes of backboardd, SpringBoard, configd or runningboardd within 60 s restart the guest"#;
pub const LAUNCHD_CRASH_POLICY_2: &str = r#"not editable on a sealed root: launchd restarts the guest after 3 crashes in 60 s of a RecoverOnCrash job"#;
pub const HOST_SERVICES_1: &str = r#"no helpers given (--helpers DIR, the output of userland/helpers/build.sh): the service files are placed, nothing starts them"#;
pub const HOST_SERVICES_2: &str = r#"no dropbear in --helpers: no debug shell (helpers/README.md says how to add one)"#;
pub const HOST_SERVICES_3: &str = r#"an edited launchd cache loads only with it: launchd_cache_loader then skips the cache's signature check (iOSPlus10 ios26-first-boot.md; vphone patches the loader instead)"#;
pub const HOST_SERVICES_4: &str = r#"posix_spawn once from the launch policy hook while launchd is exec'd, then copy launchd's bootstrap port into its task (UniXNU-droidvm DroidVMLaunchPolicy.c spawn_service_manager, droidvm_fix_ownervisor_bootstrap)"#;
pub const METAL_PLUGIN_1: &str = r#"no --metal-plugin BUNDLE: backboardd composites on the CPU"#;
pub const METAL_PLUGIN_2: &str = r#"mounted by the kernel before launchd, files shown as root's (UniXNU sheng-gpu-addon=1)"#;
pub const METAL_PLUGIN_3: &str = r#"the accelerator service must publish MetalPluginName (the bundle name without .bundle) and MetalPluginClassName, as an IOAccelerator does for Apple's driver"#;
pub const METAL_PLUGIN_4: &str = r#"; shown over /System/Library/Extensions by the kernel (addon_mounts)"#;
pub const CAMERA_PLUGIN_1: &str = r#"no --camera-plugin DIR: iOS finds no camera (CMCapture loads no create function)"#;
pub const CAMERA_PLUGIN_2: &str = r#"mounted by the kernel before launchd (hosted 0056; oneios-camera-plugin=0 turns it off)"#;
pub const CAMERA_PLUGIN_3: &str = r#"an IOService of class AppleH9CamIn (CMCapture probes for it by IOServiceMatching) and its user client AppleH9CamInUserClient for the frames"#;
pub const CAMERA_PLUGIN_4: &str = r#"; shown over /System/Library/MediaCapture by the kernel (addon_mounts, hosted 0056)"#;
pub const APP_CRYPTEX_1: &str = r#"the SystemOS volume by its cryptex path: /System over /private/preboot/Cryptexes/OS/System and /usr over .../OS/usr, not as unions (UniXNU zzyb-native-cryptex-os-view.patch)"#;
pub const APP_CRYPTEX_2: &str = r#"not copied: the kernel mounts the image set's app.img at /private/preboot/Cryptexes/App (app_cryptex)"#;
pub const APP_CRYPTEX_3: &str = r#"no --appos DIR (the extracted Cryptex1,AppOS volume): Safari's daemons are missing"#;
pub const APP_CRYPTEX_4: &str = r#"UniXNU owner-app-cryptex=1 (zzyb-native-cryptex-os-view.patch)"#;
pub const APP_CRYPTEX_5: &str = r#"the SystemOS volume by its cryptex path; not a union, or directory reads loop"#;
pub const STAGED_APPS_1: &str = r#"/private/var/staged_system_apps (the OS volume's, before Data covers /private/var)"#;
pub const STAGED_APPS_2: &str = r#"UniXNU owner-staged-apps=1; also drop LaunchServices' database at each boot, or the home screen shows Settings alone (ipados27-bringup.patch)"#;
pub const KERNEL_FEATURES_1: &str = r#"write launch_policy.disable_jobs to disabled.plist as root before each launchd start"#;
pub const KERNEL_FEATURES_2: &str = r#"start launch_policy.service_manager and hand it launchd's bootstrap port"#;
pub const KERNEL_FEATURES_3: &str = r#"sheng-no-lc=1 (zzyc-owner-skip-launch-constraints.patch)"#;
pub const KERNEL_FEATURES_4: &str = r#"our binaries are in the owner trust cache but are not platform binaries"#;
pub const KERNEL_FEATURES_5: &str = r#"the CDHashes of owner-trust.json beside Apple's three trust caches"#;
pub const KERNEL_FEATURES_6: &str = r#"sheng-gpu-addon=1, owner-app-cryptex=1 (bindfs, BINDM_FORCE_ROOT)"#;
pub const KERNEL_FEATURES_7: &str = r#"the read-only views in addon_mounts, after Data is mounted"#;
pub const KERNEL_FEATURES_8: &str = r#"a Data volume without content protection: class kept in an xattr; PosterBoard needs it for its wallpaper store"#;
pub const KERNEL_FEATURES_9: &str = r#"sheng-aks=1 sheng-aks-sls=3 offline-key-events=1 (AppleKeyStoreState, KeyStoreWrap.inc)"#;
pub const KERNEL_FEATURES_10: &str = r#"no passcode; wrap and unwrap for the keychain; /private/var/keybags stays empty"#;
pub const KERNEL_FEATURES_11: &str = r#"AppleImage4 waits for one; without it IOKit never goes quiet and configd waits 5 minutes"#;
pub const KERNEL_FEATURES_12: &str = r#"remove the MobileGestalt cache at each boot so the identity always comes from the device tree"#;
pub const KERNEL_FEATURES_13: &str = r#"for -[CADisplayMode preferredScale]: see display.scale_note"#;
pub const KERNEL_FEATURES_14: &str = r#"-[CADisplayMode preferredScale] (QuartzCore, read in 24A446's dyld_shared_cache_arm64e.01 at 0x40b1758; the cache is the one the iPad has) returns the mode's own preferred scale when it has one; else, in a virtual device, 2 or the mode's native scale field if that is more; else 2 for a mode taller than 1080 pixels and 1 otherwise. /chosen display-scale is not read there. So @2x is what it answers unchanged, and for @3x xnuhost adds two text fixups (config.c xh_scale_fixups) that make both answers 3. Not verified in a running guest: no frame of SpringBoard's has been rendered yet."#;
pub const DATA_LAYOUT_1: &str = r#"containers/Shared/SystemGroup/systemgroup.com.apple.mobilegestaltcache/Library/Caches/com.apple.MobileGestalt.plist"#;
pub const DATA_LAYOUT_2: &str = r#"a stale cache removed; it is rebuilt from the device tree"#;
pub const DATA_LAYOUT_3: &str = r#"none in the seed; built from the device tree at the first boot"#;
pub const KEYBAG_1: &str = r#"not written: the key-store stand-in of the kernel owns the keybag (--plain-keybag writes ios-sweet's plain one)"#;
pub const KEYBAG_2: &str = r#"plain keybag written: the device tree needs /defaults/no-effaceable-storage = 1 (ios-sweet tools/mkadt.py)"#;
pub const FEATURE_FLAGS_1: &str = r#"sealed root: the extension cache is Apple's and its signature holds"#;
pub const FEATURE_FLAGS_2: &str = r#"System/Library/FeatureFlags/Domain/ExtensionKit.plist"#;

pub const FEATURES: [(&str, &str, &str); 11] = [
    (r#"launch-policy"#, r#"droidvm-disable-jobs / native_board_launch_policy"#, r#"write launch_policy.disable_jobs to disabled.plist as root before each launchd start"#),
    (r#"service-manager"#, r#"owner-service-manager=1"#, r#"start launch_policy.service_manager and hand it launchd's bootstrap port"#),
    (r#"no-launch-constraints"#, r#"sheng-no-lc=1 (zzyc-owner-skip-launch-constraints.patch)"#, r#"our binaries are in the owner trust cache but are not platform binaries"#),
    (r#"owner-trust"#, r#"/chosen/memory-map/TrustCache with an owner module"#, r#"the CDHashes of owner-trust.json beside Apple's three trust caches"#),
    (r#"addon-mounts"#, r#"sheng-gpu-addon=1, owner-app-cryptex=1 (bindfs, BINDM_FORCE_ROOT)"#, r#"the read-only views in addon_mounts, after Data is mounted"#),
    (r#"staged-apps"#, r#"owner-staged-apps=1"#, r#"staged_apps"#),
    (r#"data-protection"#, r#"owner-dataprotect=1"#, r#"a Data volume without content protection: class kept in an xattr; PosterBoard needs it for its wallpaper store"#),
    (r#"key-store"#, r#"sheng-aks=1 sheng-aks-sls=3 offline-key-events=1 (AppleKeyStoreState, KeyStoreWrap.inc)"#, r#"no passcode; wrap and unwrap for the keychain; /private/var/keybags stays empty"#),
    (r#"software-aes"#, r#"SoftwareAES (IOAESAccelerator)"#, r#"AppleImage4 waits for one; without it IOKit never goes quiet and configd waits 5 minutes"#),
    (r#"gestalt-cache-drop"#, r#"native_gestalt_cache_drop"#, r#"remove the MobileGestalt cache at each boot so the identity always comes from the device tree"#),
    (r#"text-fixups"#, r#"/chosen/text-fixups (native-text-fixup patch)"#, r#"for -[CADisplayMode preferredScale]: see display.scale_note"#),
];
