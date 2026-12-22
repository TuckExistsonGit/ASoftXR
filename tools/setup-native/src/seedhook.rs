//! The seed job of a system whose seed a Python hook changes (iOS 27's image-hook, iOS 16's image-hook-ios16, watchOS's
//! image-hook-watchos), without a helper VM: what hosted27-seed.sh, hosted16-seed.sh and hostedwatch-seed.sh did, in one parameterised
//! job. The OS volume is read from its records (no mount); the hook (userland/image-hook, ported to Rust: rt_hook.rs) reads that volume's records itself and changes the Data copy, and
//! the image tool's `seed-pack` packs the
//! result (a child of this binary).
//!
//! Exit codes as the scripts': 3 = an input is not what the pins say, 2 = not set up right, 4 = reading, copying or packing failed,
//! 5 = the hook failed, 6 = an output is wrong. Every failure first prints "ASOFT: TAG-fail STAGE: WHY".

use crate::apfscopy;
use crate::kernel::{out, sha256_file, spawn_logged};
use clap::Args as ClapArgs;
use oneios_common::pyjson::{self, Value};
use oneios_image::apfs::ApfsTree;
use std::fs;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::time::Instant;

#[derive(ClapArgs, Debug)]
pub struct Args {
    #[arg(long)]
    pub tag: String,
    #[arg(long)]
    pub build: String,
    /// The OS version the pins name (27.0.1, 16.7.16, 27.2): checked against SystemVersion.plist
    #[arg(long)]
    pub version: String,
    #[arg(long)]
    pub epoch: i64,
    /// What tree-copy must report
    #[arg(long)]
    pub entries: usize,
    /// The folder of the OS volume that is the Data copy's source
    #[arg(long, default_value = "private/var")]
    pub subdir: String,
    /// os.img
    #[arg(long)]
    pub os: PathBuf,
    /// systemos.img (iOS 16 only: the cryptex that holds the shared cache)
    #[arg(long)]
    pub systemos: Option<PathBuf>,
    /// The folder the job works and answers in
    #[arg(long)]
    pub work: PathBuf,
    /// The unpacked kit
    #[arg(long)]
    pub kit: PathBuf,
    /// The helpers (signed guest binaries), the Metal bundle and the config folder, relative to the kit
    #[arg(long, default_value = "bin/helpers")]
    pub helpers: String,
    #[arg(long, default_value = "bin/NativeAdrenoMetal.bundle")]
    pub metal_plugin: String,
    #[arg(long, default_value = "oneios/userland/config")]
    pub config: String,
    /// The UI scale and ONEIOS_ROOTTWEAK_ARGS of the image build
    #[arg(long)]
    pub scale: Option<i64>,
    #[arg(long, default_value = "", allow_hyphen_values = true)]
    pub roottweak_args: String,
    /// A path that must be in the OS volume (else exit 3), as the scripts' "it is not the OS volume" checks
    #[arg(long = "require")]
    pub require: Vec<String>,
    /// A file the hook must leave under the overlay folder (userland/boot-contract.json ...)
    #[arg(long = "overlay-file")]
    pub overlay_files: Vec<String>,
    /// iOS 27: the device name written by the job (and its host name)
    #[arg(long)]
    pub device_name: Option<String>,
    #[arg(long)]
    pub host_name: Option<String>,
    /// The commit the kit is from, and whether its tree was dirty (tweaks.json)
    #[arg(long, default_value = "")]
    pub commit: String,
    #[arg(long, default_value = "true")]
    pub dirty: String,
    /// Which hook: ios27 (roottweak + image-hook), ios16 (image-hook-ios16), watchos (image-hook-watchos) or visionos (image-hook-visionos)
    #[arg(long, default_value = "ios27")]
    pub kind: String,
    /// visionOS: the folder of the six synthetic rooms (seedrooms.rs adds them to the seed)
    #[arg(long)]
    pub rooms: Option<PathBuf>,
    /// visionOS: the files added with the rooms (preferences/FeatureFlags/...)
    #[arg(long)]
    pub seed_extra: Option<PathBuf>,
    /// The hook's path in the kit (its SHA-256 goes into tweaks.json)
    #[arg(long, default_value = "oneios/userland/image-hook")]
    pub hook: String,
    /// loose (iOS 27: the hook may remove entries) or strict (entries == the copy's + added, added > 0)
    #[arg(long, default_value = "loose")]
    pub seed_check: String,
    /// The device tree's payload (inputs/devicetree.bin): identity.adt is made of it (iOS 16, watchOS)
    #[arg(long)]
    pub devicetree: Option<PathBuf>,
    /// ONEIOS_AUTOLOCK of the iOS 16 hook (seconds)
    #[arg(long)]
    pub autolock: Option<String>,
    /// The label of the hook in tweaks.json (userland/image-hook)
    #[arg(long, default_value = "userland/image-hook")]
    pub hook_label: String,
}

struct Job {
    tag: String,
    stage: String,
    started: Instant,
    last: u64,
}

impl Job {
    fn die(&self, code: i32, why: &str) -> ! {
        out(&format!("ASOFT: {}-fail {}: {}", self.tag, self.stage, why));
        std::process::exit(code);
    }
    fn progress(&self, pct: u64, text: &str) {
        out(&format!("ASOFT: progress {} {}", pct, text));
    }
    fn timing(&mut self, name: &str) {
        let now = self.started.elapsed().as_secs();
        out(&format!("ASOFT: {}-time {} {} s", self.tag, name, now - self.last));
        self.last = now;
    }
}

// ---------------------------------------------------------------------------------------------------- the skeleton

/// The object of @path in @tree, links followed (in the volume, as a mount follows them): None when there is no such entry.
pub fn resolve(tree: &ApfsTree, path: &str) -> Result<Option<(u64, u16)>, String> {
    let mut want: Vec<String> = path.split('/').filter(|p| !p.is_empty()).map(String::from).collect();
    let mut hops = 0;
    'again: loop {
        let mut oid = 2u64;
        let mut walked: Vec<String> = Vec::new();
        for (i, part) in want.iter().enumerate() {
            let ents = tree.list(oid).map_err(|e| e.to_string())?;
            let Some(e) = ents.into_iter().rev().find(|e| e.name == *part) else { return Ok(None) };
            if e.kind == 10 {
                hops += 1;
                if hops > 16 {
                    return Err(format!("{path}: more than 16 links"));
                }
                let t = tree.xattr(e.id, "com.apple.fs.symlink").map_err(|e| e.to_string())?.unwrap_or_default();
                let end = t.iter().position(|b| *b == 0).unwrap_or(t.len());
                let target = String::from_utf8_lossy(&t[..end]).into_owned();
                let mut next: Vec<String> = if target.starts_with('/') { Vec::new() } else { walked.clone() };
                for c in target.split('/').filter(|c| !c.is_empty()) {
                    match c {
                        "." => {}
                        ".." => {
                            next.pop();
                        }
                        c => next.push(c.to_string()),
                    }
                }
                next.extend(want[i + 1..].iter().cloned());
                want = next;
                continue 'again;
            }
            walked.push(part.clone());
            oid = e.id;
        }
        let st = tree.stat(oid).map_err(|e| e.to_string())?;
        return Ok(Some((oid, st.mode)));
    }
}

/// The OS volume of an APFS image as the hook reads it.
pub struct ApfsRoot<'a>(pub &'a ApfsTree, pub String);

impl crate::rt_tree::OsRoot for ApfsRoot<'_> {
    fn read(&self, path: &str) -> Result<Option<Vec<u8>>, String> {
        match resolve(self.0, path)? {
            Some((oid, mode)) if mode as u32 & 0o170000 == 0o100000 => self.0.read_file(oid).map(Some).map_err(|e| e.to_string()),
            _ => Ok(None),
        }
    }
    fn exists(&self, path: &str) -> Result<bool, String> {
        Ok(resolve(self.0, path)?.is_some())
    }
    fn listdir(&self, path: &str) -> Result<Vec<String>, String> {
        match resolve(self.0, path)? {
            Some((oid, mode)) if mode as u32 & 0o170000 == 0o040000 => {
                let mut v: Vec<String> = self.0.list(oid).map_err(|e| e.to_string())?.into_iter().map(|e| e.name).collect();
                v.sort_by(|a, b| a.as_bytes().cmp(b.as_bytes()));
                v.dedup();
                Ok(v)
            }
            _ => Ok(Vec::new()),
        }
    }
    fn describe(&self) -> String {
        self.1.clone()
    }
}

/// ProductVersion and ProductBuildVersion of a SystemVersion.plist's bytes.
fn version_of(data: &[u8]) -> Option<(String, String)> {
    let p = if data.starts_with(b"bplist") { crate::plist::parse_binary(data).ok()? } else { crate::plist::parse_xml_strings(data)? };
    let g = |k: &str| match p.get(k) {
        Some(crate::plist::P::Str(s)) => Some(s.clone()),
        _ => None,
    };
    Some((g("ProductVersion")?, g("ProductBuildVersion")?))
}

fn subst(v: &str, map: &[(&str, String)]) -> String {
    let mut s = v.to_string();
    for (k, val) in map {
        s = s.replace(&format!("{{{k}}}"), val);
    }
    s
}

fn is_build(s: &str) -> bool {
    crate::kernel::is_build_number(s)
}

pub fn main(a: Args) -> i32 {
    let mut j = Job { tag: a.tag.clone(), stage: "start".into(), started: Instant::now(), last: 0 };
    run(&mut j, &a);
    0
}

fn run(j: &mut Job, a: &Args) {
    let tag = a.tag.clone();
    let me = std::env::current_exe().unwrap_or_else(|_| PathBuf::from("/proc/self/exe"));
    let sw = &a.work;
    let w = |n: &str| sw.join(n);

    j.stage = "inputs".into();
    j.progress(1, "Checking the inputs");
    if !is_build(&a.build) {
        j.die(2, &format!("build '{}' is not a build number", a.build));
    }
    if a.kind == "ios27" && !a.kit.join(&a.config).join("daemons.toml").is_file() {
        j.die(2, &format!("the kit has no {}/daemons.toml", a.config));
    }
    let mut head = [0u8; 36];
    if !a.os.exists() {
        j.die(2, "no os.img");
    }
    if fs::File::open(&a.os).and_then(|mut f| f.read_exact(&mut head)).is_err() || &head[32..36] != b"NXSB" {
        j.die(3, "os.img is not an APFS container");
    }
    if let Some(s) = &a.systemos {
        if fs::File::open(s).and_then(|mut f| f.read_exact(&mut head)).is_err() || &head[32..36] != b"NXSB" {
            j.die(3, "systemos.img is not an APFS container");
        }
    }
    out(&format!("ASOFT: {tag} setup tool asoft-setup (OneiOS's image code and our own, the hook ported to Rust; no helper VM)"));
    j.timing("inputs");

    j.stage = "mount".into();
    j.progress(4, "Opening the OS volume");
    let os = a.os.to_string_lossy().into_owned();
    let tree = match ApfsTree::open_volume(&os, 0, false) {
        Ok(t) => t,
        Err(e) => j.die(4, &format!("the OS volume cannot be opened ({e})")),
    };
    let vers = match resolve(&tree, "System/Library/CoreServices/SystemVersion.plist") {
        Ok(Some((id, _))) => tree.read_file(id).ok().and_then(|d| version_of(&d)),
        _ => None,
    };
    let want = (a.version.clone(), a.build.clone());
    match &vers {
        Some(v) if *v == want => {}
        Some(v) => j.die(3, &format!("os.img is '{} {}', the pins say '{} {}'", v.0, v.1, want.0, want.1)),
        None => j.die(3, &format!("os.img is 'unreadable', the pins say '{} {}'", want.0, want.1)),
    }
    for r in &a.require {
        match resolve(&tree, r) {
            Ok(Some(_)) => {}
            _ => j.die(3, &format!("os.img has no {r}: it is not the {} {} OS volume", a.version, a.build)),
        }
    }
    out(&format!("ASOFT: {tag} os.img is {} {}", want.0, want.1));
    let systree = match &a.systemos {
        Some(s) => match ApfsTree::open_volume(&s.to_string_lossy(), 0, false) {
            Ok(t) => Some(t),
            Err(e) => j.die(4, &format!("the SystemOS volume cannot be opened ({e})")),
        },
        None => None,
    };
    j.timing("mount");

    j.stage = "clean".into();
    if fs::create_dir_all(sw).is_err() {
        j.die(2, "the work folder cannot be made");
    }
    for f in ["data", "data.meta.json", "overlay", "osroot", "sysroot", "owners.tsv", "hook-info.json", "tweaks.json", "seed.json", "data.seed", "sums.txt", "hook.log"] {
        let p = w(f);
        if p.is_dir() {
            let _ = fs::remove_dir_all(&p);
        } else {
            let _ = fs::remove_file(&p);
        }
    }

    // ---- 1. the copy of /private/var
    j.stage = "tree-copy".into();
    j.progress(8, "Copying /private/var");
    let last = std::sync::atomic::AtomicU64::new(8);
    let copied = apfscopy::tree_copy(&os, 0, &a.subdir, &w("data").to_string_lossy(), &w("data.meta.json").to_string_lossy(), &|bytes| {
        let pct = (8 + bytes.min(1_300_000_000) * 37 / 1_300_000_000).min(45);
        if pct > last.fetch_max(pct, std::sync::atomic::Ordering::Relaxed) {
            out(&format!("ASOFT: progress {} Copying /private/var ({} MB so far)", pct, bytes / 1048576));
        }
    });
    let copied = match copied {
        Ok(d) => d,
        Err(e) => j.die(4, &format!("tree-copy of /private/var failed ({e})")),
    };
    let said = format!("copied {} entries{}", copied.entries, if copied.skipped.is_empty() { String::new() } else { format!(", skipped {} special files", copied.skipped.len()) });
    out(&said);
    if !said.starts_with(&format!("copied {} entries", a.entries)) || (copied.entries != a.entries) {
        j.die(3, &format!("tree-copy said '{}', the pins say 'copied {} entries'", said, a.entries));
    }
    j.timing("tree-copy");

    // ---- 2. the hook (userland/image-hook, ported: rt_hook.rs), run on the OS volume's records and the Data copy
    j.stage = "hook".into();
    j.progress(46, "Changing the copy for the hosted mode");
    let _ = fs::create_dir_all(w("overlay"));
    let _ = fs::write(w("owners.tsv"), b"");
    let _ = fs::write(w("hook-info.json"), b"");
    let root = ApfsRoot(&tree, os.clone());
    let sysroot = systree.as_ref().map(|t| ApfsRoot(t, a.systemos.as_ref().map(|p| p.to_string_lossy().into_owned()).unwrap_or_default()));
    let hargs = crate::rt_hook::HookArgs {
        data: w("data"),
        overlay: w("overlay"),
        owners: w("owners.tsv"),
        info: w("hook-info.json"),
        build: a.build.clone(),
        helpers: Some(a.kit.join(&a.helpers)),
        metal_plugin: Some(a.kit.join(&a.metal_plugin)),
        camera_plugin: None,
        scale: a.scale,
        roottweak_args: a.roottweak_args.clone(),
        config: a.kit.join(&a.config),
    };
    let ran: Result<String, String> = match a.kind.as_str() {
        "ios27" => crate::rt_hook::run(&root, &hargs),
        "ios16" | "watchos" | "visionos" => {
            let g = crate::hk_guests::GuestArgs {
                data: w("data"),
                overlay: w("overlay"),
                owners: Some(w("owners.tsv")),
                info: Some(w("hook-info.json")),
                build: Some(a.build.clone()),
                scale: a.scale.map(|x| x.to_string()),
                autolock: a.autolock.clone(),
                plain_keybag: false,
            };
            if a.kind == "ios16" {
                crate::hk_guests::ios16(&root, sysroot.as_ref().map(|r| r as &dyn crate::rt_tree::OsRoot), &g).map(|_| String::new())
            } else if a.kind == "visionos" {
                crate::hk_guests::visionos(&root, &g).map(|_| String::new())
            } else {
                crate::hk_guests::watchos(&root, &g).map(|_| String::new())
            }
        }
        other => j.die(2, &format!("hook kind '{other}' is not ios27, ios16, watchos or visionos")),
    };
    match ran {
        Ok(report) => {
            let _ = fs::write(w("hook.log"), &report);
        }
        Err(e) => {
            out(&format!("ASOFT: {tag}-log {e}"));
            j.die(5, "the userland hook failed (exit 1)");
        }
    }
    drop(root);
    drop(tree);
    drop(systree);
    for f in &a.overlay_files {
        if !w("overlay").join(f).is_file() {
            j.die(6, &format!("the hook left no overlay/{f}"));
        }
    }
    let info = fs::read_to_string(w("hook-info.json")).unwrap_or_default();
    if info.is_empty() {
        j.die(6, "the hook wrote no hook-info.json");
    }
    // what build.sh passes to `manifest --tweaks`
    let hook_path = a.kit.join(&a.hook);
    let hook_sha = sha256_file(&hook_path).unwrap_or_default();
    let info_v = match pyjson::parse(&info) {
        Ok(v) => v,
        Err(_) => j.die(6, "tweaks.json"),
    };
    let tweaks = Value::Dict(vec![
        ("hook".into(), Value::str(&a.hook_label)),
        ("hook_sha256".into(), Value::str(hook_sha)),
        ("commit".into(), Value::str(&a.commit)),
        ("dirty".into(), Value::Bool(a.dirty == "true")),
        ("info".into(), info_v),
    ]);
    let _ = fs::write(w("tweaks.json"), format!("{}\n", pyjson::dumps(&tweaks, None, false)));
    j.timing("hook");

    // ---- 2b. the device name (iOS 27)
    if let (Some(name), Some(host)) = (&a.device_name, &a.host_name) {
        j.stage = "name".into();
        let data = w("data");
        if !data.join("preferences").is_dir() {
            j.die(3, "the copy of /private/var has no preferences folder");
        }
        let sc = data.join("preferences/SystemConfiguration");
        if sc.exists() || fs::symlink_metadata(&sc).is_ok() {
            j.die(3, &format!("the copy already has preferences/SystemConfiguration, the pins say iOS {} ships none", a.version));
        }
        if fs::create_dir(&sc).is_err() {
            j.die(6, "preferences/SystemConfiguration could not be made");
        }
        let plist = format!(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n<plist version=\"1.0\">\n<dict>\n\t<key>System</key>\n\t<dict>\n\t\t<key>Network</key>\n\t\t<dict>\n\t\t\t<key>HostNames</key>\n\t\t\t<dict>\n\t\t\t\t<key>LocalHostName</key>\n\t\t\t\t<string>{host}</string>\n\t\t\t</dict>\n\t\t</dict>\n\t\t<key>System</key>\n\t\t<dict>\n\t\t\t<key>ComputerName</key>\n\t\t\t<string>{name}</string>\n\t\t\t<key>ComputerNameEncoding</key>\n\t\t\t<integer>134217984</integer>\n\t\t\t<key>HostName</key>\n\t\t\t<string>{host}</string>\n\t\t</dict>\n\t</dict>\n</dict>\n</plist>\n"
        );
        if fs::write(sc.join("preferences.plist"), plist).is_err() {
            j.die(6, "preferences.plist could not be written");
        }
        {
            use std::os::unix::fs::PermissionsExt;
            if fs::set_permissions(&sc, fs::Permissions::from_mode(0o755)).is_err() || fs::set_permissions(sc.join("preferences.plist"), fs::Permissions::from_mode(0o644)).is_err() {
                j.die(6, "the modes of preferences/SystemConfiguration could not be set");
            }
        }
        let mut owners = fs::read(w("owners.tsv")).unwrap_or_default();
        if !owners.is_empty() && *owners.last().unwrap() != b'\n' {
            owners.push(b'\n');
        }
        owners.extend_from_slice(b"preferences/SystemConfiguration\t0\t0\t755\npreferences/SystemConfiguration/preferences.plist\t0\t0\t644\n");
        if fs::write(w("owners.tsv"), owners).is_err() {
            j.die(6, "the owner rules of the device name could not be added");
        }
        out(&format!("ASOFT: {tag} device name '{name}' (host {host})"));
        j.timing("name");
    }

    // ---- 3. the seed
    j.stage = "seed-pack".into();
    j.progress(56, "Packing the Data seed");
    let rc = spawn_logged(
        &me,
        &[
            "image".into(),
            "seed-pack".into(),
            w("data").to_string_lossy().into_owned(),
            w("data.meta.json").to_string_lossy().into_owned(),
            w("data.seed").to_string_lossy().into_owned(),
            "--epoch".into(),
            a.epoch.to_string(),
            "--owners".into(),
            w("owners.tsv").to_string_lossy().into_owned(),
        ],
        &w("seed.json"),
    );
    if !matches!(rc, Ok(0)) {
        let text = fs::read_to_string(w("seed.json")).unwrap_or_default();
        for l in text.lines().rev().take(6).collect::<Vec<_>>().into_iter().rev() {
            out(&format!("ASOFT: {tag}-log {l}"));
        }
        j.die(4, "seed-pack failed");
    }
    let sj = fs::read_to_string(w("seed.json")).unwrap_or_default();
    out(sj.trim_end());
    let ok = pyjson::parse(&sj).ok().map(|s| {
        let n = |k: &str| s.get(k).and_then(Value::as_int).unwrap_or(-1);
        s.get("format").and_then(Value::as_str) == Some("tar")
            && s.get("root").and_then(Value::as_str) == Some("/private/var")
            && if a.seed_check == "strict" { n("entries") == a.entries as i128 + n("added") && n("added") > 0 } else { n("entries") > a.entries as i128 - 100 && n("added") > 2 }
            && n("changed") >= 0
    });
    if ok != Some(true) {
        j.die(6, "seed.json is not what seed-pack prints");
    }
    if fs::metadata(w("data.seed")).map(|m| m.len() == 0).unwrap_or(true) {
        j.die(6, "seed-pack made no data.seed");
    }
    // ---- 3a. visionOS: the synthetic rooms and the feature flag, behind the seed's own members
    let mut sj = sj;
    if a.kind == "visionos" {
        j.stage = "rooms".into();
        j.progress(80, "Putting the rooms into the seed");
        let (Some(rooms), Some(extra)) = (&a.rooms, &a.seed_extra) else {
            j.die(2, "no --rooms or --seed-extra")
        };
        let done = match crate::seedrooms::append(&w("data.seed"), rooms, extra, a.epoch as u64) {
            Ok(d) => d,
            Err(e) => j.die(4, &format!("the rooms could not be added to the seed ({e})")),
        };
        let v = match pyjson::parse(&sj) {
            Ok(Value::Dict(items)) => items
                .into_iter()
                .map(|(k, v)| {
                    let v = if k == "entries" { Value::Int(v.as_int().unwrap_or(0) + done.members as i128) } else { v };
                    (k, v)
                })
                .collect(),
            _ => j.die(6, "seed.json"),
        };
        sj = format!("{}\n", pyjson::dumps(&Value::Dict(v), None, false));
        let _ = fs::write(w("seed.json"), &sj);
        out(&format!("ASOFT: {tag} rooms: {} folders and files added, data.seed {} bytes", done.members, done.bytes));
        j.timing("rooms");
    }
    // the copy is not needed any more (the phone's room counts)
    let _ = fs::remove_dir_all(w("data"));
    let _ = fs::remove_file(w("data.meta.json"));
    let _ = fs::remove_file(w("owners.tsv"));
    j.timing("seed-pack");

    // ---- 3b. identity.adt (iOS 16 and watchOS): the device tree's /product, /baseband and the board name
    let mut extra_first: Vec<String> = Vec::new();
    if let Some(dt) = &a.devicetree {
        j.stage = "identity".into();
        j.progress(88, "Making the device description");
        let make = if a.kind == "visionos" { crate::hk_guests::make_identity_vision } else { crate::hk_guests::make_identity };
        match make(dt, &w("identity.adt")) {
            Ok(line) => out(&line),
            Err(e) => {
                out(&format!("make-identity: {e}"));
                j.die(5, "make-identity.py failed");
            }
        }
        if fs::metadata(w("identity.adt")).map(|m| m.len() == 0).unwrap_or(true) {
            j.die(6, "make-identity.py made no identity.adt");
        }
        extra_first.push("identity.adt".to_string());
        j.timing("identity");
    }

    // ---- 4. what the runner checks after the unpack: data.seed, then every overlay file sorted as LC_ALL=C sorts
    j.stage = "sums".into();
    j.progress(86, "Hashing the seed");
    let mut files: Vec<String> = Vec::new();
    fn walk(base: &Path, dir: &Path, out: &mut Vec<String>) {
        if let Ok(rd) = fs::read_dir(dir) {
            for e in rd.flatten() {
                let p = e.path();
                if p.is_dir() {
                    walk(base, &p, out);
                } else if p.is_file() {
                    out.push(p.strip_prefix(base).unwrap().to_string_lossy().replace('\\', "/"));
                }
            }
        }
    }
    walk(sw, &w("overlay"), &mut files);
    files.sort_by(|x, y| x.as_bytes().cmp(y.as_bytes()));
    let mut sums = String::new();
    for f in std::iter::once("data.seed".to_string()).chain(extra_first).chain(files) {
        match sha256_file(&w(&f)) {
            Ok(h) => sums.push_str(&format!("{h}  {f}\n")),
            Err(_) => j.die(6, "sums.txt"),
        }
    }
    let _ = fs::write(w("sums.txt"), &sums);
    print!("{sums}");
    j.timing("sums");
    j.stage = "done".into();
    j.progress(100, "Done");
    let size = fs::metadata(w("data.seed")).map(|m| m.len()).unwrap_or(0);
    out(&format!("ASOFT: {tag} ok: data.seed {size} bytes, {}, {}", &sums[..16], sj.trim().replace('\n', "")));
    let _ = Path::new("");
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn placeholders_are_replaced() {
        let m = vec![("DATA", "/w/data".to_string()), ("KIT", "/k".to_string())];
        assert_eq!(subst("{KIT}/bin/helpers", &m), "/k/bin/helpers");
        assert_eq!(subst("{DATA}:{DATA}", &m), "/w/data:/w/data");
        assert_eq!(subst("nothing", &m), "nothing");
    }
}
