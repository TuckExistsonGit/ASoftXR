//! The hooks of the two other hosted systems in Rust: userland/image-hook-watchos (watchOS) and image-hook-ios16 (iOS 16), and
//! make-identity.py (the identity.adt of a device tree). Each is a "first-boot minimal" hook: the Data seed stays the OS volume's own
//! /private/var plus a few preference files and folders. The files they write, their order and their words are the Python hooks'.
//! (Python: tools/setup-native/tests/compare-guests.sh compares them over synthetic volumes.)

use crate::plist::{self, P};
use crate::rt_tree::{OsRoot, R};
use oneios_common::pyjson::{self, Value};
use std::collections::BTreeMap;
use std::fs;
use std::os::unix::fs::PermissionsExt;
use std::path::{Path, PathBuf};

const NEEDED: [&str; 6] = ["mobile", "root", "tmp", "db", "run", "log"];
const ROOT: (u32, u32) = (0, 0);
const MOBILE: (u32, u32) = (501, 501);
const LOGD: (u32, u32) = (272, 272);
const PREFS: &str = "mobile/Library/Preferences";
const SYSTEM_VERSION: &str = "System/Library/CoreServices/SystemVersion.plist";
const NEVER: i64 = 2147483647;

fn s(x: &str) -> Value {
    Value::str(x)
}

fn list_s(v: &[String]) -> Value {
    Value::List(v.iter().map(|x| Value::str(x)).collect())
}

/// The Data seed on disk and the owner rules for the owners file: modes are set here, owners only recorded (the hook is not root).
struct Seed {
    data: PathBuf,
    owners: BTreeMap<String, (u32, u32, u32)>,
}

impl Seed {
    fn host(&self, path: &str) -> PathBuf {
        let mut p = self.data.clone();
        for c in path.split('/') {
            p.push(c);
        }
        p
    }

    /// Makes `path` and the missing folders above it (those 0755, owner `owner`); a folder that is there is left as it is.
    fn mkdir(&mut self, path: &str, owner: (u32, u32), mode: u32) -> R<bool> {
        let mut made = false;
        let parts: Vec<&str> = path.split('/').collect();
        for i in 1..=parts.len() {
            let sub = parts[..i].join("/");
            let host = self.host(&sub);
            if !host.is_dir() {
                fs::create_dir(&host).map_err(|e| format!("{}: {e}", host.display()))?;
                let m = if i == parts.len() { mode } else { 0o755 };
                fs::set_permissions(&host, fs::Permissions::from_mode(m)).map_err(|e| e.to_string())?;
                self.owners.insert(sub, (owner.0, owner.1, m));
                made = true;
            }
        }
        Ok(made)
    }

    /// A file, in a folder made (owner's) when missing.
    fn write(&mut self, path: &str, data: &[u8], owner: (u32, u32), mode: u32) -> R<()> {
        if let Some((dir, _)) = path.rsplit_once('/') {
            self.mkdir(dir, owner, 0o755)?;
        }
        let host = self.host(path);
        fs::write(&host, data).map_err(|e| format!("{}: {e}", host.display()))?;
        fs::set_permissions(&host, fs::Permissions::from_mode(mode)).map_err(|e| e.to_string())?;
        self.owners.insert(path.to_string(), (owner.0, owner.1, mode));
        Ok(())
    }

    fn read_plist(&self, path: &str) -> R<Option<P>> {
        let host = self.host(path);
        if !host.is_file() {
            return Ok(None);
        }
        plist::parse(&fs::read(&host).map_err(|e| e.to_string())?).map(Some).map_err(|e| format!("{path}: {e}"))
    }

    /// Sets `values` in mobile's `domain` preferences, keeping the other keys. Binary plist, 501:501, 0600. The keys, sorted.
    fn merge_pref(&mut self, domain: &str, values: Vec<(&str, P)>) -> R<Vec<String>> {
        self.mkdir(PREFS, MOBILE, 0o755)?;
        let path = format!("{PREFS}/{domain}.plist");
        let mut have = self.read_plist(&path)?.unwrap_or(P::Dict(Vec::new()));
        let mut keys: Vec<String> = values.iter().map(|(k, _)| k.to_string()).collect();
        for (k, v) in values {
            have.set(k, v);
        }
        self.write(&path, &plist::dumps_binary(&have), MOBILE, 0o600)?;
        keys.sort();
        Ok(keys)
    }

    fn write_owners(&self, path: &Path) -> R<()> {
        use std::io::Write;
        let mut f = fs::OpenOptions::new().append(true).create(true).open(path).map_err(|e| e.to_string())?;
        for (p, (uid, gid, mode)) in &self.owners {
            writeln!(f, "{p}\t{uid}\t{gid}\t{mode:o}").map_err(|e| e.to_string())?;
        }
        Ok(())
    }
}

pub struct GuestArgs {
    pub data: PathBuf,
    pub overlay: PathBuf,
    pub owners: Option<PathBuf>,
    pub info: Option<PathBuf>,
    /// ONEIOS_BUILD
    pub build: Option<String>,
    pub scale: Option<String>,
    /// ONEIOS_AUTOLOCK (iOS 16): seconds as text
    pub autolock: Option<String>,
    pub plain_keybag: bool,
}

fn version_plist(root: &dyn OsRoot, who: &str) -> R<P> {
    root.read_plist(SYSTEM_VERSION)?.ok_or_else(|| format!("{who}: {}/{SYSTEM_VERSION} cannot be read", root.describe()))
}

fn pstr(p: &P, k: &str) -> Option<String> {
    match p.get(k) {
        Some(P::Str(x)) => Some(x.clone()),
        _ => None,
    }
}

fn opt(v: Option<String>) -> Value {
    v.map(|x| Value::Str(x)).unwrap_or(Value::Null)
}

fn missing_dirs(data: &Path, who: &str) -> R<()> {
    let missing: Vec<&str> = NEEDED.iter().copied().filter(|d| !data.join(d).is_dir()).collect();
    if missing.is_empty() {
        Ok(())
    } else {
        Err(format!("{who}: the seed has no private/var/{}", missing.join(", ")))
    }
}

fn write_json(path: &Path, v: &Value, newline: bool) -> R<()> {
    let mut t = pyjson::dumps(v, Some(2), false);
    if newline {
        t.push('\n');
    }
    fs::write(path, t).map_err(|e| format!("{}: {e}", path.display()))
}

// ---------------------------------------------------------------------------------------------------- watchOS

const WATCH_LEFT_OUT: [&str; 11] = [
    "iOS launchd job disable list (roottweak daemons.toml) and boot-contract.json",
    "owner-trust.json (owner CDHash module of the trust cache): none, the static trust cache only",
    "oneios-seed first-start unpacker (the hosted kernel unpacks data.seed itself)",
    "Metal plug-in (NativeAdrenoMetal) and its trust entries; camera plug-in",
    "guest helpers: oneios-init, oneios-mg, oneios-bootstat, oneios-thermal",
    "MobileGestalt cache and the iPhone device config (device-iphone18,2.toml)",
    "the iOS preference groups setup, watchdogs, awake, coreanimation, dictation (the watch groups nanobuddy, screen, migration are written instead)",
    "activation data ark (mobileactivationd): the log says Bricked: 0, none is invented",
    "plain systembag.kb (--plain-keybag)",
    "launchd.plist fixes of the QEMU route (Carousel/backboardd _Conclave, driverkitd product:supports-driverkit): need the OS volume, which is read-only here; port as kernel policy or seed prefs",
    "xnuhost text fixups (baseband, UI scale, mach_absolute_time): all keyed to build 24A446, none for 24S118",
];

const MAPPED_CACHE: &str = "mobile/Library/Caches/MappedImageCache";

/// image-hook-watchos
pub fn watchos(root: &dyn OsRoot, a: &GuestArgs) -> R<()> {
    const WHO: &str = "image-hook-watchos";
    let version = version_plist(root, WHO)?;
    let want = a.build.clone().filter(|b| !b.is_empty());
    if let Some(w) = &want {
        if pstr(&version, "ProductBuildVersion").as_deref() != Some(w) {
            return Err(format!("{WHO}: the OS volume is {}, the profile says {w}", pstr(&version, "ProductBuildVersion").unwrap_or_else(|| "None".into())));
        }
    }
    let cache = "System/Library/Caches/com.apple.dyld/dyld_shared_cache_arm64e";
    if !root.exists(cache)? {
        return Err(format!("{WHO}: no shared cache at {}/{cache} (watchOS keeps it in the OS volume)", root.describe()));
    }
    missing_dirs(&a.data, WHO)?;
    let build = match pstr(&version, "ProductBuildVersion") {
        Some(b) if !b.is_empty() => b,
        _ => return Err(format!("{WHO}: SystemVersion.plist has no ProductBuildVersion")),
    };
    let mut seed = Seed { data: a.data.clone(), owners: BTreeMap::new() };
    let mut prefs: Vec<(String, Vec<String>)> = Vec::new();
    prefs.push((
        "com.apple.nanobuddy".into(),
        seed.merge_pref("com.apple.nanobuddy", vec![("ForceNoBuddy", P::Bool(true)), ("SetupDone", P::Bool(true)), ("SetupVersion", P::Int(100))])?,
    ));
    prefs.push((
        "com.apple.system.prefs".into(),
        seed.merge_pref("com.apple.system.prefs", vec![("AutoScreenOffSeconds", P::Int(86400)), ("DisableAutoDim", P::Bool(true))])?,
    ));
    prefs.push(("com.apple.demo-settings".into(), seed.merge_pref("com.apple.demo-settings", vec![("EnableNanoTetheredDemoMode", P::Bool(true))])?));
    prefs.push((".GlobalPreferences".into(), seed.merge_pref(".GlobalPreferences", vec![("BKNoWatchdogs", P::Bool(true)), ("FBDisableWatchdog", P::Bool(true))])?));
    prefs.push((
        "com.apple.Carousel".into(),
        seed.merge_pref(
            "com.apple.Carousel",
            vec![("DisableAutoDim", P::Bool(true)), ("AutoScreenOffSeconds", P::Int(86400)), ("BKNoWatchdogs", P::Bool(true)), ("FBDisableWatchdog", P::Bool(true))],
        )?,
    ));
    prefs.push((
        "com.apple.migration".into(),
        seed.merge_pref(
            "com.apple.migration",
            vec![
                ("LastSystemVersion", P::Str(build.clone())),
                ("DMUserDataDisposition", P::dict(vec![("SyntheticDidUpgrade", P::Bool(false)), ("buildVersion", P::Str(build.clone()))])),
            ],
        )?,
    ));
    seed.mkdir(MAPPED_CACHE, MOBILE, 0o755)?;
    seed.mkdir(&format!("{MAPPED_CACHE}/com.apple.nanotimekit.ClockFaceSnapshots"), MOBILE, 0o755)?;
    let folders = vec![MAPPED_CACHE.to_string(), format!("{MAPPED_CACHE}/com.apple.nanotimekit.ClockFaceSnapshots")];
    if let Some(o) = &a.owners {
        seed.write_owners(o)?;
    }
    let out = a.overlay.join("userland");
    fs::create_dir_all(&out).map_err(|e| e.to_string())?;
    let scale = a.scale.clone().filter(|x| !x.is_empty()).unwrap_or_else(|| "2".into());
    if scale != "2" && scale != "3" {
        return Err(format!("{WHO}: ONEIOS_SCALE '{scale}' is not 2 or 3"));
    }
    fs::write(out.join("xnuhost.conf"), format!("# written by image-hook-watchos: the UI scale of this image (a Series 9 is @2x)\nscale={scale}\n")).map_err(|e| e.to_string())?;
    let report = Value::Dict(vec![
        ("tool".into(), s("userland/image-hook-watchos")),
        ("mode".into(), s("first-boot-minimal")),
        ("build".into(), opt(pstr(&version, "ProductBuildVersion"))),
        ("product".into(), opt(pstr(&version, "ProductName"))),
        ("version".into(), opt(pstr(&version, "ProductVersion"))),
        ("layout".into(), s("single-volume")),
        ("shared_cache".into(), s(cache)),
        ("scale".into(), Value::Int(scale.parse().unwrap())),
        ("seed".into(), s("the OS volume's private/var plus the preferences and folders below")),
        ("preferences".into(), Value::Dict(prefs.iter().map(|(d, k)| (format!("{PREFS}/{d}.plist"), list_s(k))).collect())),
        ("folders".into(), list_s(&folders)),
        ("left_out".into(), Value::List(WATCH_LEFT_OUT.iter().map(|x| s(x)).collect())),
    ]);
    write_json(&out.join("watchos-first-boot.json"), &report, true)?;
    if let Some(i) = &a.info {
        write_json(i, &report, false)?;
    }
    Ok(())
}

// ---------------------------------------------------------------------------------------------------- visionOS

const VISION_LEFT_OUT: [&str; 3] = [
    "launchd sandbox stub, staged apps + libxpc lwcr, persona step (QEMU route: edits of the root)",
    "job disable list (rootx-churn.py), synthetic rooms, FeatureFlags RealityEnvironment/ShowEnvironmentsOnSimulator",
    "Metal plug-in, guest helpers, MobileGestalt cache, owner trust list",
];

/// image-hook-visionos (setup/phone/guests/image-hook-visionos is the Python it is compared with).
pub fn visionos(root: &dyn OsRoot, a: &GuestArgs) -> R<()> {
    const WHO: &str = "image-hook-visionos";
    let version = version_plist(root, WHO)?;
    let build = pstr(&version, "ProductBuildVersion").unwrap_or_default();
    let want = a.build.clone().filter(|b| !b.is_empty());
    if build.is_empty() || want.as_ref().map_or(false, |w| *w != build) {
        return Err(format!("{WHO}: the OS volume is {build}, the profile says {}", want.unwrap_or_default()));
    }
    let cache = "System/Library/Caches/com.apple.dyld/dyld_shared_cache_arm64e";
    if !root.exists(cache)? {
        return Err(format!("{WHO}: no shared cache at {cache}"));
    }
    missing_dirs(&a.data, WHO)?;
    let mut seed = Seed { data: a.data.clone(), owners: BTreeMap::new() };
    // usermanagerd aborts when /private/var/keybags, where it writes its persona manifest, is missing
    let keybags = seed.host("keybags");
    if !keybags.is_dir() {
        fs::create_dir(&keybags).map_err(|e| e.to_string())?;
        fs::set_permissions(&keybags, fs::Permissions::from_mode(0o755)).map_err(|e| e.to_string())?;
        seed.owners.insert("keybags".into(), (ROOT.0, ROOT.1, 0o755));
    }
    let mut prefs: Vec<(String, Vec<String>)> = Vec::new();
    prefs.push(("com.apple.purplebuddy".into(), seed.merge_pref("com.apple.purplebuddy", vec![("ForceNoBuddy", P::Bool(true))])?));
    // without the IR cameras UXM cannot make that plug-in's expert and stops
    let uxm = "com.apple.userexperiencemanagerd";
    let mut deny = match seed.read_plist(&format!("{PREFS}/{uxm}.plist"))?.as_ref().and_then(|d| d.get("PluginDenyList")) {
        Some(P::Array(l)) => l.clone(),
        _ => Vec::new(),
    };
    let camera = "RealityCameraUXMPlugin.plugin";
    if !deny.iter().any(|x| matches!(x, P::Str(n) if n == camera)) {
        deny.push(P::Str(camera.into()));
    }
    prefs.push((uxm.into(), seed.merge_pref(uxm, vec![("PluginDenyList", P::Array(deny))])?));
    prefs.push((".GlobalPreferences".into(), seed.merge_pref(".GlobalPreferences", vec![("BKNoWatchdogs", P::Bool(true)), ("FBDisableWatchdog", P::Bool(true))])?));
    prefs.push((
        "com.apple.migration".into(),
        seed.merge_pref(
            "com.apple.migration",
            vec![
                ("LastSystemVersion", P::Str(build.clone())),
                ("DMUserDataDisposition", P::dict(vec![("SyntheticDidUpgrade", P::Bool(false)), ("buildVersion", P::Str(build.clone()))])),
            ],
        )?,
    ));
    if let Some(o) = &a.owners {
        seed.write_owners(o)?;
    }
    let out = a.overlay.join("userland");
    fs::create_dir_all(&out).map_err(|e| e.to_string())?;
    let scale = a.scale.clone().filter(|x| !x.is_empty()).unwrap_or_else(|| "2".into());
    if scale != "2" && scale != "3" {
        return Err(format!("{WHO}: ONEIOS_SCALE '{scale}' is not 2 or 3"));
    }
    fs::write(out.join("xnuhost.conf"), format!("# written by image-hook-visionos: the UI scale of this image\nscale={scale}\n")).map_err(|e| e.to_string())?;
    let report = Value::Dict(vec![
        ("tool".into(), s("userland/image-hook-visionos")),
        ("mode".into(), s("first-boot-minimal")),
        ("build".into(), s(&build)),
        ("product".into(), opt(pstr(&version, "ProductName"))),
        ("version".into(), opt(pstr(&version, "ProductVersion"))),
        ("layout".into(), s("single-volume")),
        ("shared_cache".into(), s(cache)),
        ("scale".into(), Value::Int(scale.parse().unwrap())),
        ("preferences".into(), Value::Dict(prefs.iter().map(|(d, k)| (format!("{PREFS}/{d}.plist"), list_s(k))).collect())),
        ("left_out".into(), Value::List(VISION_LEFT_OUT.iter().map(|x| s(x)).collect())),
    ]);
    write_json(&out.join("visionos-first-boot.json"), &report, true)?;
    if let Some(i) = &a.info {
        write_json(i, &report, false)?;
    }
    Ok(())
}

// ---------------------------------------------------------------------------------------------------- iOS 16

const IOS16_LEFT_OUT: [&str; 8] = [
    "launchd.plist edits of the QEMU route (_PanicOnCrash renamed, CommCenter/driverkitd/bluetoothd jobs removed): the OS volume is read-only; the runtime decides the launch policy",
    "plug-ins moved to PlugIns.disabled (MacinTalkAUSP, SiriTTSSynthesizerAU, KonaSynthesizer, AegirPoster): OS-volume edits",
    "VirtualAudio HAL plug-in and MediaToolbox StartRecorderServer: OS-volume edits",
    "activation data ark (mobileactivationd): its system container does not exist in a fresh seed; the log of the first boots will say what is needed",
    "plain systembag.kb (written only with ONEIOS_PLAIN_KEYBAG=1)",
    "MobileGestalt cache, device tree and boot arguments (xnuhost builds its own tree; the iOS 16 boot arguments are the runtime's)",
    "guest helpers (oneios-init, -mg, -bootstat, -thermal), the Metal and camera plug-ins, owner trust list: none exist for iOS 16 yet",
    "the 20F66/24A446 text fixups of roottweak (keybagd, QuartzCore vsync, baseband): keyed to other builds",
];

const KEYBAG: &[u8] = b"<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n<plist version=\"1.0\"><dict><key>KeyBagKeys</key><data>U1dFRVQ=</data></dict></plist>\n";

fn data_layout(seed: &mut Seed, plain_keybag: bool) -> R<Vec<String>> {
    let mut made: Vec<String> = Vec::new();
    for (path, owner, mode) in [
        ("containers/Bundle", (33, 33), 0o755),
        ("containers/Data/System", ROOT, 0o755),
        ("containers/Shared/SystemGroup", ROOT, 0o755),
        ("containers/Temp", ROOT, 0o755),
        ("keybags", ROOT, 0o700),
        ("mobile/tmp", MOBILE, 0o755),
        ("vm", ROOT, 0o755),
    ] {
        if seed.mkdir(path, owner, mode)? {
            made.push(path.to_string());
        }
    }
    for (path, mode) in [("db/diagnostics", 0o751), ("db/uuidtext", 0o755), ("db/diagnostics/timesync", 0o755)] {
        if seed.mkdir(path, LOGD, mode)? {
            made.push(path.to_string());
        }
        let m = format!("{path}/.migrated");
        if !seed.host(&m).exists() {
            seed.write(&m, b"", LOGD, 0o644)?;
            made.push(m);
        }
    }
    if plain_keybag {
        seed.write("keybags/systembag.kb", KEYBAG, ROOT, 0o600)?;
        made.push("keybags/systembag.kb".into());
    }
    Ok(made)
}

/// image-hook-ios16. @sysroot: the SystemOS volume (the cryptex that holds the shared cache), when it is given.
pub fn ios16(root: &dyn OsRoot, sysroot: Option<&dyn OsRoot>, a: &GuestArgs) -> R<()> {
    const WHO: &str = "image-hook-ios16";
    let version = version_plist(root, WHO)?;
    let build = match pstr(&version, "ProductBuildVersion") {
        Some(b) if !b.is_empty() => b,
        _ => return Err(format!("{WHO}: SystemVersion.plist has no ProductBuildVersion")),
    };
    if let Some(w) = a.build.clone().filter(|b| !b.is_empty()) {
        if build != w {
            return Err(format!("{WHO}: the OS volume is {build}, the profile says {w}"));
        }
    }
    let pv = pstr(&version, "ProductVersion").unwrap_or_default();
    if !pv.starts_with("16.") {
        return Err(format!("{WHO}: the OS volume is iOS {pv}, this hook is for iOS 16"));
    }
    let mut cache: Option<String> = None;
    if let Some(sr) = sysroot {
        let folder = "System/Library/Caches/com.apple.dyld";
        let found: Vec<String> = sr.listdir(folder)?.into_iter().filter(|n| n.starts_with("dyld_shared_cache_arm64")).collect();
        match found.first() {
            Some(f) => cache = Some(format!("{folder}/{f}")),
            None => return Err(format!("{WHO}: no shared cache in {}/{folder} (iOS 16 keeps it in the SystemOS cryptex)", sr.describe())),
        }
    }
    missing_dirs(&a.data, WHO)?;
    let scale = a.scale.clone().filter(|x| !x.is_empty()).unwrap_or_else(|| "3".into());
    if scale != "2" && scale != "3" {
        return Err(format!("{WHO}: ONEIOS_SCALE '{scale}' is not 2 or 3"));
    }
    let autolock: i64 = match a.autolock.clone().filter(|x| !x.is_empty()) {
        None => NEVER,
        Some(t) => t.trim().parse().map_err(|_| format!("{WHO}: ONEIOS_AUTOLOCK '{t}' is not a number of seconds"))?,
    };
    if !(0..=NEVER).contains(&autolock) {
        return Err(format!("{WHO}: ONEIOS_AUTOLOCK {autolock} is outside 0..{NEVER}"));
    }

    let mut seed = Seed { data: a.data.clone(), owners: BTreeMap::new() };
    let layout = data_layout(&mut seed, a.plain_keybag)?;
    let mut groups: Vec<(String, Vec<String>)> = Vec::new();
    groups.push((
        "com.apple.migration".into(),
        seed.merge_pref(
            "com.apple.migration",
            vec![
                ("LastSystemVersion", P::Str(build.clone())),
                ("DMUserDataDisposition", P::dict(vec![("SyntheticDidUpgrade", P::Bool(false)), ("buildVersion", P::Str(build.clone()))])),
            ],
        )?,
    ));
    groups.push((
        "com.apple.purplebuddy".into(),
        seed.merge_pref(
            "com.apple.purplebuddy",
            vec![("SetupDone", P::Bool(true)), ("SetupFinishedAllSteps", P::Bool(true)), ("SetupVersion", P::Int(11)), ("daemonizeNeedsToRun", P::Bool(false))],
        )?,
    ));
    let nb: Vec<(&str, P)> = [
        "ShouldRunDiagnosticsMiniBuddy",
        "ShouldRunHSA2MiniBuddy",
        "ShouldRunKeychainSyncMiniBuddy",
        "ShouldRunMesaMiniBuddy",
        "ShouldRunPaymentMiniBuddy",
        "ShouldRunStandardMiniBuddy",
        "SilentICDPUpgrade",
    ]
    .iter()
    .map(|k| (*k, P::Bool(false)))
    .collect();
    groups.push(("com.apple.purplebuddy.notbackedup".into(), seed.merge_pref("com.apple.purplebuddy.notbackedup", nb)?));
    groups.push((
        "com.apple.managedconfiguration.notbackedup".into(),
        seed.merge_pref("com.apple.managedconfiguration.notbackedup", vec![("LockdownActivationIndicatesCloudConfigurationAvailable", P::Bool(false))])?,
    ));
    groups.push((
        ".GlobalPreferences".into(),
        seed.merge_pref(".GlobalPreferences", vec![("AppleLanguages", P::Array(vec![P::s("en")])), ("AppleLocale", P::s("en_US"))])?,
    ));
    let mut sb: Vec<(&str, P)> = vec![
        ("BKNoWatchdogs", P::Bool(true)),
        ("FBLaunchWatchdogExceptions", P::dict(vec![("com.apple.purplebuddy", P::Real(100.0))])),
        ("MCForceShowCloudConfigurationUI", P::Bool(false)),
    ];
    if autolock != 0 {
        sb.push(("SBMinimumLockscreenIdleTime", P::Int(86400)));
    }
    groups.push(("com.apple.springboard".into(), seed.merge_pref("com.apple.springboard", sb)?));
    let mut locked: Vec<String> = Vec::new();
    if autolock != 0 {
        for name in ["UserSettings.plist", "EffectiveUserSettings.plist", "PublicInfo/PublicEffectiveUserSettings.plist"] {
            let path = format!("mobile/Library/UserConfigurationProfiles/{name}");
            let mut have = seed.read_plist(&path)?.unwrap_or(P::Dict(Vec::new()));
            // have.setdefault('restrictedValue', {}).setdefault('maxInactivity', {})['value'] = seconds
            if have.get("restrictedValue").is_none() {
                have.set("restrictedValue", P::Dict(Vec::new()));
            }
            let mut rv = have.get("restrictedValue").cloned().unwrap();
            if !matches!(rv, P::Dict(_)) {
                return Err(format!("{WHO}: {path}: restrictedValue is not a dictionary"));
            }
            if rv.get("maxInactivity").is_none() {
                rv.set("maxInactivity", P::Dict(Vec::new()));
            }
            let mut mi = rv.get("maxInactivity").cloned().unwrap();
            if !matches!(mi, P::Dict(_)) {
                return Err(format!("{WHO}: {path}: maxInactivity is not a dictionary"));
            }
            mi.set("value", P::Int(autolock as i128));
            rv.set("maxInactivity", mi);
            have.set("restrictedValue", rv);
            seed.write(&path, &plist::dumps_binary(&have), MOBILE, 0o644)?;
            locked.push(path);
        }
    }
    if let Some(o) = &a.owners {
        seed.write_owners(o)?;
    }
    let out = a.overlay.join("userland");
    fs::create_dir_all(&out).map_err(|e| e.to_string())?;
    fs::write(out.join("xnuhost.conf"), format!("# written by image-hook-ios16: the UI scale of this image (an iPhone X is @3x)\nscale={scale}\n")).map_err(|e| e.to_string())?;
    let report = Value::Dict(vec![
        ("tool".into(), s("userland/image-hook-ios16")),
        ("mode".into(), s("first-boot-minimal")),
        ("build".into(), s(&build)),
        ("product".into(), opt(pstr(&version, "ProductName"))),
        ("version".into(), opt(pstr(&version, "ProductVersion"))),
        ("layout".into(), s("cryptexes")),
        ("shared_cache".into(), opt(cache)),
        ("scale".into(), Value::Int(scale.parse().unwrap())),
        ("auto_lock_seconds".into(), if autolock != 0 { Value::Int(autolock as i128) } else { Value::Null }),
        ("seed".into(), s("the OS volume's private/var plus the preferences, settings and folders below")),
        ("preferences".into(), Value::Dict(groups.iter().map(|(d, k)| (format!("{PREFS}/{d}.plist"), list_s(k))).collect())),
        ("auto_lock_files".into(), list_s(&locked)),
        ("data_layout_made".into(), list_s(&layout)),
        ("left_out".into(), Value::List(IOS16_LEFT_OUT.iter().map(|x| s(x)).collect())),
    ]);
    write_json(&out.join("ios16-first-boot.json"), &report, true)?;
    if let Some(i) = &a.info {
        write_json(i, &report, false)?;
    }
    Ok(())
}

// ---------------------------------------------------------------------------------------------------- make-identity.py

const SCRUB: [&str; 14] = [
    "serial-number", "mlb-serial-number", "unique-chip-id", "unique-device-id", "ecid", "imei", "meid", "udid", "mac-address", "wifi-address", "bluetooth-address",
    "ethernet-address", "boot-nonce", "random-seed",
];

struct Node {
    props: Vec<(String, Vec<u8>, u32)>,
    kids: Vec<Node>,
}

fn dt_parse(d: &[u8], mut o: usize, depth: usize) -> R<(Node, usize)> {
    if depth > 64 {
        return Err("tree too deep".into());
    }
    let rd = |at: usize| -> R<u32> { Ok(u32::from_le_bytes(d.get(at..at + 4).ok_or("the tree is cut")?.try_into().unwrap())) };
    let (nprops, nkids) = (rd(o)?, rd(o + 4)?);
    o += 8;
    let mut props = Vec::new();
    for _ in 0..nprops {
        let name_raw = d.get(o..o + 32).ok_or("the tree is cut")?;
        let end = name_raw.iter().position(|b| *b == 0).unwrap_or(32);
        let name = String::from_utf8(name_raw[..end].to_vec()).map_err(|_| "a property name is not UTF-8")?;
        let raw = rd(o + 32)?;
        let n = (raw & 0x7fff_ffff) as usize;
        o += 36;
        if o + n > d.len() {
            return Err("property runs past the tree".into());
        }
        props.push((name, d[o..o + n].to_vec(), raw >> 31));
        o += (n + 3) & !3;
    }
    let mut kids = Vec::new();
    for _ in 0..nkids {
        let (k, no) = dt_parse(d, o, depth + 1)?;
        kids.push(k);
        o = no;
    }
    Ok((Node { props, kids }, o))
}

fn name_of(n: &Node) -> String {
    n.props.iter().find(|(k, _, _)| k == "name").map(|(_, v, _)| String::from_utf8_lossy(v.strip_suffix(&[0]).unwrap_or(v)).into_owned()).unwrap_or_default()
}

fn get<'a>(n: &'a Node, key: &str) -> Option<&'a Vec<u8>> {
    n.props.iter().find(|(k, _, _)| k == key).map(|(_, v, _)| v)
}

fn child<'a>(n: &'a Node, name: &str) -> Option<&'a Node> {
    n.kids.iter().find(|k| name_of(k) == name)
}

fn flat(n: &Node) -> Vec<u8> {
    let mut out = Vec::new();
    out.extend_from_slice(&(n.props.len() as u32).to_le_bytes());
    out.extend_from_slice(&(n.kids.len() as u32).to_le_bytes());
    for (k, v, flag) in &n.props {
        let mut name = k.as_bytes().to_vec();
        name.resize(32, 0);
        out.extend_from_slice(&name);
        out.extend_from_slice(&((v.len() as u32) | (flag << 31)).to_le_bytes());
        out.extend_from_slice(v);
        out.extend(std::iter::repeat(0).take((4 - v.len() % 4) % 4));
    }
    for k in &n.kids {
        out.extend_from_slice(&flat(k));
    }
    out
}

fn scrubbed(key: &str, flag: u32) -> bool {
    let low = key.to_lowercase();
    flag == 1 || SCRUB.iter().any(|p| low.starts_with(p)) || low.starts_with("die-id")
}

fn keep(n: &Node) -> Vec<(String, Vec<u8>, u32)> {
    n.props.iter().filter(|(k, _, f)| !scrubbed(k, *f)).map(|(k, v, _)| (k.clone(), v.clone(), 0)).collect()
}

fn make(src: &[u8]) -> R<Node> {
    let (tree, end) = dt_parse(src, 0, 0)?;
    if end != src.len() {
        return Err("bytes after the device tree".into());
    }
    for key in ["model", "target-type"] {
        if get(&tree, key).is_none() {
            return Err(format!("the source tree has no {key}"));
        }
    }
    let product = child(&tree, "product").ok_or("the source tree has no /product")?;
    let mut root_props: Vec<(String, Vec<u8>, u32)> = vec![("name".into(), b"device-tree\0".to_vec(), 0)];
    for key in ["model", "target-type", "compatible"] {
        if let Some(v) = get(&tree, key) {
            root_props.push((key.to_string(), v.clone(), 0));
        }
    }
    root_props.push(("#address-cells".into(), 2u32.to_le_bytes().to_vec(), 0));
    root_props.push(("#size-cells".into(), 2u32.to_le_bytes().to_vec(), 0));
    let mut p = Node { props: keep(product), kids: Vec::new() };
    if let Some(c) = child(product, "audio") {
        p.kids.push(Node { props: keep(c), kids: Vec::new() });
    }
    let mut kids = vec![p];
    if let Some(bb) = child(&tree, "baseband") {
        kids.push(Node { props: keep(bb), kids: Vec::new() });
    }
    Ok(Node { props: root_props, kids })
}

fn check(data: &[u8]) -> R<Node> {
    let (tree, end) = dt_parse(data, 0, 0)?;
    if end != data.len() {
        return Err("bytes after the device tree".into());
    }
    if child(&tree, "product").is_none() || get(&tree, "model").is_none() || get(&tree, "target-type").is_none() {
        return Err("the identity tree has no model, target-type or /product".into());
    }
    match get(&tree, "compatible") {
        Some(c) if c.split(|b| *b == 0).next().map_or(false, |x| !x.is_empty()) => {}
        _ => return Err("no board name in compatible".into()),
    }
    fn walk(n: &Node, path: &str) -> R<()> {
        for (k, _, flag) in &n.props {
            if *flag != 0 || SCRUB.iter().any(|p| k.to_lowercase().starts_with(p)) || k.to_lowercase().starts_with("die-id") {
                return Err(format!("{path}/{k}: a device-specific property"));
            }
        }
        for c in &n.kids {
            walk(c, &format!("{path}/{}", name_of(c)))?;
        }
        Ok(())
    }
    walk(&tree, "")?;
    Ok(tree)
}

/// make-identity.py DeviceTree identity.adt: the line it prints.
pub fn make_identity(src: &Path, out: &Path) -> R<String> {
    let mut data = fs::read(src).map_err(|e| format!("{}: {e}", src.display()))?;
    if data.starts_with(&[0x30, 0x82]) || data.get(..32).map_or(false, |h| h.windows(4).any(|w| w == b"IM4P")) {
        data = oneios_image::im4p::decode(&data).map_err(|e| e.to_string())?.1;
    }
    let tree = make(&data)?;
    let blob = flat(&tree);
    check(&blob)?;
    fs::write(out, &blob).map_err(|e| e.to_string())?;
    Ok(format!(
        "identity: {}, {} bytes ({} nodes: {})",
        out.display(),
        blob.len(),
        tree.kids.len(),
        tree.kids.iter().map(name_of).collect::<Vec<_>>().join(", ")
    ))
}

/// visionOS's identity: make-identity.py's tree of the N301 device tree, then the two edits that make it say it is the virtual
/// headset V201 and not the hardware (the PC's adt-set.py and product-id edit): /target-type "VPHONE600" (the hardware-only
/// daemons stay out) and /product/product-id, the 20 bytes wakeboardd reads as V201 (no display co-processor wanted).
pub fn make_identity_vision(src: &Path, out: &Path) -> R<String> {
    const V201: [u8; 20] = [0x67, 0xfe, 0xcd, 0xa6, 0xc2, 0x16, 0x27, 0x2c, 0xcc, 0xef, 0xab, 0x6a, 0xc0, 0xca, 0x56, 0xd2, 0xdf, 0x04, 0xa7, 0xa1];
    let line = make_identity(src, out)?;
    let (mut tree, _) = dt_parse(&fs::read(out).map_err(|e| e.to_string())?, 0, 0)?;
    let target = tree.props.iter_mut().find(|(k, _, _)| k == "target-type").ok_or("the identity has no target-type")?;
    target.1 = b"VPHONE600\0".to_vec();
    let product = tree.kids.iter_mut().find(|k| name_of(k) == "product").ok_or("the identity has no /product")?;
    let id = product.props.iter_mut().find(|(k, _, _)| k == "product-id").ok_or("/product has no product-id")?;
    if id.1.len() != V201.len() {
        return Err(format!("/product/product-id is {} bytes, not {}", id.1.len(), V201.len()));
    }
    id.1 = V201.to_vec();
    let blob = flat(&tree);
    check(&blob)?;
    fs::write(out, &blob).map_err(|e| e.to_string())?;
    Ok(format!("{line}; as the virtual headset V201, {} bytes", blob.len()))
}
