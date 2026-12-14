//! userland/roottweak/tweaks.py and cli.py's `apply` in Rust, for the sealed layout (the OS volume is Apple's image and is only read;
//! every change goes to the Data tree or into the boot contract). The rw layout of the Python tool, which writes a root of our own,
//! is not here: no setup of the app makes one.
//!
//! The order of the tweaks, the words of every report line and the contents of every file are the Python tool's, byte for byte: the
//! long texts are generated from its source (rt_texts.rs), the JSON is `json.dump(indent=2, sort_keys=True)` (pyjson), the plists are
//! plistlib's (plist.rs).

use crate::plist::P;
use crate::rt_cfg::{self as cfg, Daemons, Device, Pref};
use crate::rt_texts as tx;
use crate::rt_tree::{Manifest, OsRoot, Tree, MOBILE, R, ROOT};
use oneios_common::pyjson::{self, Value};
use std::collections::BTreeSet;
use std::fs;
use std::path::{Path, PathBuf};

const SCHEMA: i128 = 1;
const ONEIOS: &str = "oneios";
const ONEIOS_GUEST: &str = "/private/var/oneios";
const HELPERS: [&str; 4] = ["oneios-init", "oneios-bootstat", "oneios-mg", "oneios-thermal"];
const LOGD: (u32, u32) = (272, 272);
const SYSTEM_VERSION: &str = "System/Library/CoreServices/SystemVersion.plist";

fn s(x: &str) -> Value {
    Value::str(x)
}

fn obj(v: Vec<(&str, Value)>) -> Value {
    Value::Dict(v.into_iter().map(|(k, v)| (k.to_string(), v)).collect())
}

fn list_s(v: &[String]) -> Value {
    Value::List(v.iter().map(|x| Value::str(x)).collect())
}

/// `--option` values of `roottweak apply` that the sealed layout reads.
#[derive(Default, Clone)]
pub struct Options {
    pub build: Option<String>,
    pub any_version: bool,
    pub groups: Vec<String>,
    pub without_groups: Vec<String>,
    pub keep: Vec<String>,
    pub disable: Vec<String>,
    pub helpers: Option<PathBuf>,
    pub metal_plugin: Option<PathBuf>,
    pub camera_plugin: Option<PathBuf>,
    pub metal_plugin_unchecked: bool,
    pub metal_clients: Vec<String>,
    pub no_prefs: Vec<String>,
    pub lighter_visuals: bool,
    pub plain_keybag: bool,
    pub scale: Option<i64>,
}

struct Cx<'a> {
    root: &'a dyn OsRoot,
    data: Tree,
    mf: Manifest,
    device: Device,
    daemons: Daemons,
    prefs: Vec<Pref>,
    o: Options,
    results: Vec<Value>,
    build: String,
    trusted: Vec<Value>,
    contract: Vec<(String, Value)>,
    tweak: String,
}

impl<'a> Cx<'a> {
    fn say(&mut self, state: &str, item: &str, note: &str, labels: Option<&[String]>) {
        let mut r = vec![("tweak".to_string(), s(&self.tweak)), ("state".to_string(), s(state)), ("item".to_string(), s(item))];
        let mut text = note.to_string();
        if let Some(l) = labels {
            let shown = if l.len() > 6 { format!("{} and {} more (report.json)", l[..6].join(", "), l.len() - 6) } else { l.join(", ") };
            text = if note.is_empty() { shown } else { format!("{note}: {shown}") };
            r.push(("note".to_string(), s(&text)));
            r.push(("labels".to_string(), list_s(l)));
        } else {
            r.push(("note".to_string(), s(&text)));
        }
        self.results.push(Value::Dict(r));
    }

    fn c(&mut self, key: &str) -> &mut Value {
        if !self.contract.iter().any(|(k, _)| k == key) {
            self.contract.push((key.to_string(), Value::Null));
        }
        &mut self.contract.iter_mut().find(|(k, _)| k == key).unwrap().1
    }

    fn cset(&mut self, key: &str, v: Value) {
        *self.c(key) = v;
    }

    fn cpush(&mut self, key: &str, v: Value) {
        if let Value::List(l) = self.c(key) {
            l.push(v);
        }
    }

    fn mkdir(&mut self, path: &str, owner: (u32, u32), mode: u32) -> R<()> {
        self.data.mkdir(&mut self.mf, path, owner, mode)
    }

    fn write(&mut self, path: &str, data: &[u8], owner: (u32, u32), mode: u32) -> R<bool> {
        self.data.write(&mut self.mf, path, data, owner, mode, None)
    }
}

// ---------------------------------------------------------------------------------------------------- the tweaks

fn version(cx: &mut Cx) -> R<()> {
    let plist = cx.root.read_plist(SYSTEM_VERSION)?;
    let empty = match &plist {
        None => true,
        Some(P::Dict(d)) => d.is_empty(),
        Some(_) => false,
    };
    if empty || !cx.root.exists("sbin/launchd")? {
        return Err(format!("{}: not an iOS root (no SystemVersion.plist or no sbin/launchd)", cx.root.describe()));
    }
    let p = plist.unwrap();
    let get = |k: &str| match p.get(k) {
        Some(P::Str(x)) => Some(x.clone()),
        _ => None,
    };
    let build = cx.o.build.clone().or_else(|| get("ProductBuildVersion"));
    let have = get("ProductVersion");
    let want = cx.device.str_of("device", "version");
    let Some(build) = build.filter(|b| !b.is_empty()) else { return Err("SystemVersion.plist names no build; give --build".into()) };
    cx.build = build.clone();
    let name = get("ProductName").unwrap_or_else(|| "None".to_string());
    let have_s = have.clone().unwrap_or_else(|| "None".to_string());
    if have.as_deref() != Some(want.as_str()) {
        if !cx.o.any_version {
            return Err(format!("the root is {name} {have_s} ({build}); the profile is for {want}. --any-version applies it anyway"));
        }
        cx.say("applied", "version", &format!("root is {have_s} ({build}), profile is for {want}: applied anyway (--any-version)"), None);
    } else {
        cx.say("kept", "version", &format!("{name} {have_s} ({build})"), None);
    }
    Ok(())
}

fn cache_of(cx: &Cx) -> R<P> {
    match cx.root.read_plist(cfg::CACHE)? {
        Some(c @ P::Dict(_)) => Ok(c),
        _ => Err(format!("{}: no launchd job cache in this root", cfg::CACHE)),
    }
}

fn jetsam_files(cx: &Cx) -> R<Vec<String>> {
    Ok(cx
        .root
        .listdir(cfg::DAEMONS_DIR)?
        .into_iter()
        .filter(|n| n.starts_with("com.apple.jetsamproperties.") && n.ends_with(".plist"))
        .map(|n| format!("{}/{n}", cfg::DAEMONS_DIR))
        .collect())
}

fn launchd_jobs(cx: &mut Cx) -> R<()> {
    let mut wanted = cx.daemons.selected(&cx.o.groups, &cx.o.without_groups, &cx.o.keep)?;
    for label in cx.o.disable.clone() {
        if cx.daemons.keep.contains(&label) {
            let why = cx.daemons.keep_reasons.get(&label).cloned().unwrap_or_else(|| "see daemons.toml [keep]".to_string());
            cx.say("applied", &format!("warning: {label}"), &format!("{}{why}", tx::LAUNCHD_JOBS_1), None);
        }
        wanted.insert(label, "by hand".to_string());
    }
    let cache = cache_of(cx)?;
    let have = cfg::jobs(&cache);
    let present: Vec<String> = wanted.keys().filter(|l| have.contains_key(*l)).cloned().collect();
    let missing: Vec<String> = wanted.keys().filter(|l| !have.contains_key(*l)).cloned().collect();
    let absent_keep: Vec<String> = cx.daemons.keep.iter().filter(|l| !have.contains_key(*l)).cloned().collect();

    let path = format!("{}/disabled.plist", cfg::OVERRIDES_DIR);
    let existing = cx.data.read_plist(&path)?.unwrap_or(P::Dict(Vec::new()));
    let merged = cfg::overrides(&existing, &present);
    cx.mkdir(cfg::OVERRIDES_DIR, ROOT, 0o755)?;
    let changed = cx.data.write_plist(&mut cx.mf, &path, &merged, ROOT, 0o644, false, None)?;
    let marker = format!("{}/disabled.migrated", cfg::OVERRIDES_DIR);
    if !cx.data.exists(&marker)? {
        cx.write(&marker, b"", ROOT, 0o644)?;
    } else {
        let keep = cx.data.read(&marker)?;
        cx.write(&marker, &keep, ROOT, 0o644)?;
    }
    let mut by_group: std::collections::BTreeMap<String, usize> = Default::default();
    for l in &present {
        *by_group.entry(wanted[l].clone()).or_default() += 1;
    }
    let summary: Vec<String> = by_group.iter().map(|(g, n)| format!("{g} {n}")).collect();
    cx.say(
        if changed { "applied" } else { "kept" },
        "disabled.plist",
        &format!("{} jobs disabled on the Data volume ({}); root:wheel 0644 or launchd ignores it", present.len(), summary.join(", ")),
        None,
    );
    if !missing.is_empty() {
        cx.say("not-found", "jobs not in this root", &format!("{} of the policy's labels", missing.len()), Some(&missing));
    }
    if !absent_keep.is_empty() {
        cx.say("not-found", "kept jobs not in this root", &format!("{} of the keep list", absent_keep.len()), Some(&absent_keep));
    }
    if let Value::Dict(_) = cx.c("launch_policy") {
        cx.c("launch_policy").set("disable_jobs", list_s(&present));
    }
    // iOS 27: DisableAllowed = false loads a job although it is disabled.
    let mut forced: BTreeSet<String> = BTreeSet::new();
    for file in jetsam_files(cx)? {
        let j = cx.root.read_plist(&file)?.unwrap_or(P::Dict(Vec::new()));
        forced.extend(cfg::forced(&j));
    }
    let present_set: BTreeSet<&String> = present.iter().collect();
    let still: Vec<String> = forced.iter().filter(|l| present_set.contains(l)).cloned().collect();
    if !still.is_empty() {
        cx.c("launch_policy").set("force_enabled", list_s(&still));
        cx.say(
            "contract",
            "DisableAllowed",
            &format!(
                "{} disabled jobs are marked DisableAllowed = false in the jetsam properties and run all the same on a sealed root: {}",
                still.len(),
                still.join(", ")
            ),
            None,
        );
    } else {
        cx.say("kept", "DisableAllowed", tx::LAUNCHD_JOBS_2, None);
    }
    cx.say("contract", "launch policy", tx::LAUNCHD_JOBS_3, None);
    cx.c("launch_policy").set(
        "override",
        obj(vec![
            ("path", s(&format!("/private/var/{path}"))),
            ("marker", s(&format!("/private/var/{}/disabled.migrated", cfg::OVERRIDES_DIR))),
            ("owner", s("root:wheel")),
            ("mode", s("0644")),
            ("carried_by", s(tx::LAUNCHD_JOBS_4)),
            ("read_by_launchd", s(tx::LAUNCHD_JOBS_5)),
        ]),
    );
    Ok(())
}

fn launchd_crash_policy(cx: &mut Cx) -> R<()> {
    cx.cpush("notes", s(tx::LAUNCHD_CRASH_POLICY_1));
    cx.say("contract", "crash policy", tx::LAUNCHD_CRASH_POLICY_2, None);
    Ok(())
}

/// Copies one of our Mach-O files into the guest and notes it for the owner trust list.
fn install_binary(cx: &mut Cx, source: &Path, path: &str, mode: u32) -> R<()> {
    let data = fs::read(source).map_err(|e| format!("{}: {e}", source.display()))?;
    if !cfg::is_macho(&data) {
        return Err(format!("{}: not a Mach-O (a host build? the guest needs helpers/build.sh output)", source.display()));
    }
    let slices = cfg::describe(&data).map_err(|e| format!("{}: {e}; the guest runs only signed code", source.display()))?;
    cx.write(path, &data, ROOT, mode)?;
    let guest = format!("/private/var/{path}");
    for sl in slices {
        let mut warnings: Vec<String> = Vec::new();
        if sl.arch != "arm64e" {
            warnings.push(format!("{}, not arm64e: iOS 27 kills arm64 platform binaries at exec (Droid-VM/ownervisor build.py)", sl.arch));
        }
        if sl.page_size != 4096 {
            warnings.push(format!("signature pages are {} bytes, not 4096 (UniXNU signs with --pagesize 4096)", sl.page_size));
        }
        if let Some(p) = &sl.platform {
            if p != "ios" {
                warnings.push(format!("built for {p}, not ios"));
            }
        }
        cx.trusted.push(obj(vec![
            ("path", s(&guest)),
            ("cdhash", s(&sl.cdhash)),
            ("hash", s(&sl.hash)),
            ("identifier", s(&sl.identifier)),
            ("arch", s(&sl.arch)),
            ("page_size", Value::from(sl.page_size)),
            ("adhoc", Value::Bool(sl.adhoc)),
            ("warnings", list_s(&warnings)),
        ]));
        for w in warnings {
            cx.say("applied", &format!("warning: {guest}"), &w, None);
        }
    }
    Ok(())
}

fn conf(args: &[String], keys: &[(&str, i64)], env: &[(&str, String)]) -> Vec<u8> {
    let mut lines: Vec<String> = args.iter().map(|a| format!("arg={a}")).collect();
    // (keys and env as the Python call lists them: `env` is one of the keywords, last)
    for (k, v) in keys {
        lines.push(format!("{k}={v}"));
    }
    for (k, v) in env {
        lines.push(format!("env={k}={v}"));
    }
    (lines.join("\n") + "\n").into_bytes()
}

fn host_services(cx: &mut Cx) -> R<()> {
    for (directory, mode) in [("", 0o755), ("bin", 0o755), ("services.d", 0o755), ("enabled", 0o755), ("log", 0o755), ("state", 0o755), ("run", 0o755)] {
        let p = format!("{ONEIOS}/{directory}");
        cx.mkdir(p.trim_end_matches('/'), ROOT, mode)?;
    }
    // sorted(expect.items()): by key, as Python sorts str
    let mut expect: Vec<(String, String)> = match cx.device.table("mobilegestalt").get("expect") {
        Some(Value::Dict(d)) => d.iter().map(|(k, v)| (k.clone(), v.as_str().unwrap_or("").to_string())).collect(),
        _ => Vec::new(),
    };
    expect.sort_by(|a, b| a.0.as_bytes().cmp(b.0.as_bytes()));
    let text: String = expect.iter().map(|(k, v)| format!("{k}={v}\n")).collect();
    cx.write(&format!("{ONEIOS}/identity.expect"), text.as_bytes(), ROOT, 0o644)?;

    let mut have: BTreeSet<String> = BTreeSet::new();
    if let Some(helpers) = cx.o.helpers.clone() {
        for name in HELPERS {
            let source = helpers.join(name);
            if source.is_file() {
                install_binary(cx, &source, &format!("{ONEIOS}/bin/{name}"), 0o755)?;
                have.insert(name.to_string());
            }
        }
        let mut names: Vec<String> = fs::read_dir(&helpers).map_err(|e| e.to_string())?.flatten().map(|e| e.file_name().to_string_lossy().into_owned()).collect();
        names.sort_by(|a, b| a.as_bytes().cmp(b.as_bytes()));
        for name in names {
            let source = helpers.join(&name);
            if HELPERS.contains(&name.as_str()) || name == "oneios-seed" || name.starts_with('.') || !source.is_file() {
                continue;
            }
            let head = {
                use std::io::Read;
                let mut b = [0u8; 8];
                let n = fs::File::open(&source).and_then(|mut f| f.read(&mut b)).map_err(|e| e.to_string())?;
                b[..n].to_vec()
            };
            if cfg::is_macho(&head) {
                install_binary(cx, &source, &format!("{ONEIOS}/bin/{name}"), 0o755)?;
                have.insert(name);
            }
        }
    }
    let env: Vec<(&str, String)> = vec![("ONEIOS_ROOT", ONEIOS_GUEST.to_string()), ("PATH", format!("{ONEIOS_GUEST}/bin:/usr/bin:/bin:/usr/sbin:/sbin"))];
    let g = |n: &str| format!("{ONEIOS_GUEST}/bin/{n}");
    let services: Vec<(&str, Vec<u8>, &str)> = vec![
        // no bootstrap wait: it must report the stages before launchd's services exist
        ("bootstat", conf(&[g("oneios-bootstat")], &[("keepalive", 1), ("throttle", 10), ("bootstrap", 0)], &env), "oneios-bootstat"),
        (
            "identity",
            conf(&[g("oneios-mg"), "--expect".into(), format!("{ONEIOS_GUEST}/identity.expect")], &[("keepalive", 0), ("bootstrap", 1)], &env),
            "oneios-mg",
        ),
        (
            "dropbear",
            conf(&[g("dropbear"), "-F".into(), "-E".into(), "-R".into(), "-p".into(), "2222".into()], &[("keepalive", 1), ("throttle", 5), ("bootstrap", 1)], &env),
            "dropbear",
        ),
        // the phone's thermal pressure into notify's com.apple.system.thermalpressurelevel; needs notifyd
        ("thermal", conf(&[g("oneios-thermal")], &[("keepalive", 1), ("throttle", 10), ("bootstrap", 1)], &env), "oneios-thermal"),
    ];
    let mut enabled: Vec<String> = Vec::new();
    for (name, c, binary) in services {
        cx.write(&format!("{ONEIOS}/services.d/{name}.conf"), &c, ROOT, 0o644)?;
        if have.contains(binary) {
            cx.write(&format!("{ONEIOS}/enabled/{name}"), b"", ROOT, 0o644)?;
            enabled.push(name.to_string());
        } else {
            let p = format!("{ONEIOS}/enabled/{name}");
            cx.data.remove(&mut cx.mf, &p)?;
        }
    }
    if !have.contains("oneios-init") {
        cx.say("off", "oneios-init", tx::HOST_SERVICES_1, None);
    } else {
        let e = if enabled.is_empty() { "none".to_string() } else { enabled.join(", ") };
        cx.say("applied", "oneios-init", &format!("in {ONEIOS_GUEST}/bin; services at boot: {e}"), None);
    }
    if !have.contains("dropbear") {
        cx.say("off", "ssh", tx::HOST_SERVICES_2, None);
    }
    cx.cset(
        "launch_policy_service_manager",
        obj(vec![
            ("path", s(&format!("{ONEIOS_GUEST}/bin/oneios-init"))),
            ("args", Value::List(vec![s(ONEIOS_GUEST)])),
            ("uid", Value::Int(0)),
            ("present", Value::Bool(have.contains("oneios-init"))),
            ("how", s(tx::HOST_SERVICES_4)),
        ]),
    );
    // (it is launch_policy.service_manager: moved in place below)
    let sm = cx.contract.pop().unwrap().1;
    cx.c("launch_policy").set("service_manager", sm);
    cx.say(
        "contract",
        "service manager",
        &format!("a sealed root has no launchd label for it: the kernel starts {ONEIOS_GUEST}/bin/oneios-init (launch_policy.service_manager)"),
        None,
    );
    Ok(())
}

fn read_plist_file(path: &Path) -> R<P> {
    crate::plist::parse(&fs::read(path).map_err(|e| format!("{}: {e}", path.display()))?).map_err(|e| format!("{}: {e}", path.display()))
}

fn walk_bundle(cx: &mut Cx, source: &Path, base_name: &str) -> R<()> {
    // os.walk, top down: a folder's sub-folders (sorted) are made, then its files (sorted), then each sub-folder is entered
    fn visit(cx: &mut Cx, dir: &Path, rel: &str, base: &str) -> R<()> {
        let mut dirs: Vec<String> = Vec::new();
        let mut files: Vec<String> = Vec::new();
        for e in fs::read_dir(dir).map_err(|e| e.to_string())?.flatten() {
            let n = e.file_name().to_string_lossy().into_owned();
            if e.path().is_dir() {
                dirs.push(n);
            } else {
                files.push(n);
            }
        }
        dirs.sort_by(|a, b| a.as_bytes().cmp(b.as_bytes()));
        files.sort_by(|a, b| a.as_bytes().cmp(b.as_bytes()));
        let join = |r: &str, n: &str| if r.is_empty() { format!("{base}/{n}") } else { format!("{base}/{r}/{n}") };
        for d in &dirs {
            cx.mkdir(&join(rel, d), ROOT, 0o755)?;
        }
        for f in &files {
            let host = dir.join(f);
            let path = join(rel, f);
            if fs::symlink_metadata(&host).map(|m| m.file_type().is_symlink()).unwrap_or(false) {
                return Err(format!("{}: a symbolic link in the plugin bundle", host.display()));
            }
            let head = {
                use std::io::Read;
                let mut b = [0u8; 8];
                let n = fs::File::open(&host).and_then(|mut f| f.read(&mut b)).map_err(|e| e.to_string())?;
                b[..n].to_vec()
            };
            if cfg::is_macho(&head) {
                install_binary(cx, &host, &path, 0o755)?;
            } else {
                cx.data.copy_in_file(&mut cx.mf, &host, &path, ROOT, Some(0o644))?;
            }
        }
        for d in &dirs {
            let nr = if rel.is_empty() { d.clone() } else { format!("{rel}/{d}") };
            visit(cx, &dir.join(d), &nr, base)?;
        }
        Ok(())
    }
    visit(cx, source, "", base_name)
}

fn metal_plugin(cx: &mut Cx) -> R<()> {
    let Some(source) = cx.o.metal_plugin.clone() else {
        cx.say("off", "metal plugin", tx::METAL_PLUGIN_1, None);
        return Ok(());
    };
    let name = source.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
    let info_path = source.join("Info.plist");
    if !name.ends_with(".bundle") || !info_path.is_file() {
        return Err(format!("{}: not a .bundle with an Info.plist", source.display()));
    }
    let info = read_plist_file(&info_path)?;
    let executable = match info.get("CFBundleExecutable") {
        Some(P::Str(e)) if !e.is_empty() && source.join(e).is_file() => e.clone(),
        _ => return Err(format!("{}: Info.plist names no CFBundleExecutable that is in the bundle", source.display())),
    };
    let want = format!("{} {}", cx.device.str_of("device", "product"), cx.build);
    let marker = source.join("oneios-target");
    let have = if marker.is_file() { Some(fs::read_to_string(&marker).map_err(|e| e.to_string())?.trim().to_string()) } else { None };
    if have.as_deref() != Some(want.as_str()) && !cx.o.metal_plugin_unchecked {
        let have_r = match &have {
            Some(h) => format!("'{h}'"),
            None => "None".to_string(),
        };
        cx.say(
            "off",
            "metal plugin",
            &format!(
                "{name} not placed: it does not say it was built for this guest (its oneios-target is {have_r}, wanted '{want}'). The upstream plug-in holds addresses of the iPad's shared cache; placed as it is it would write into backboardd at wrong addresses. --metal-plugin-unchecked places it anyway"
            ),
            None,
        );
        return Ok(());
    }
    let stem = name.trim_end_matches(".bundle").to_string();
    let clients: Vec<String> = if cx.o.metal_clients.is_empty() {
        vec!["WidgetRenderer_Default".into(), "*Poster*".into(), "iconservicesagent".into(), "SBRendererService".into()]
    } else {
        cx.o.metal_clients.clone()
    };
    let client_text = format!("{}\n", clients.join("\n"));
    let base = format!("{ONEIOS}/addons/Extensions");
    let guest = format!("{ONEIOS_GUEST}/addons/Extensions");
    cx.mkdir(&format!("{base}/{name}"), ROOT, 0o755)?;
    walk_bundle(cx, &source, &format!("{base}/{name}"))?;
    cx.write(&format!("{base}/{stem}.clients"), client_text.as_bytes(), ROOT, 0o644)?;
    cx.write(&format!("{base}/{stem}.publish"), b"1\n", ROOT, 0o644)?;
    cx.cpush(
        "addon_mounts",
        obj(vec![
            ("source", s(&guest)),
            ("over", s("/System/Library/Extensions")),
            ("type", s("bindfs")),
            ("union", Value::Bool(true)),
            ("readonly", Value::Bool(true)),
            ("how", s(tx::METAL_PLUGIN_2)),
        ]),
    );
    let principal = match info.get("NSPrincipalClass") {
        Some(P::Str(p)) => s(p),
        _ => Value::Null,
    };
    cx.cset(
        "metal",
        obj(vec![
            ("bundle", s(&format!("/System/Library/Extensions/{name}"))),
            ("executable", s(&executable)),
            ("principal_class", principal),
            ("clients", list_s(&clients)),
            ("kernel", s(tx::METAL_PLUGIN_3)),
        ]),
    );
    cx.say("applied", "metal plugin", &format!("{name} in {guest}; clients: {}{}", clients.join(", "), tx::METAL_PLUGIN_4), None);
    Ok(())
}

fn camera_plugin(cx: &mut Cx) -> R<()> {
    let Some(source) = cx.o.camera_plugin.clone() else {
        cx.say("off", "camera plugin", tx::CAMERA_PLUGIN_1, None);
        return Ok(());
    };
    let name = "H9ISP.mediacapture";
    let host = if source.is_dir() { source.join(name) } else { source.clone() };
    if host.file_name().map(|n| n.to_string_lossy().into_owned()).as_deref() != Some(name) || !host.is_file() {
        return Err(format!("{}: no {name} (the output of userland/camera/build.sh)", source.display()));
    }
    let base = format!("{ONEIOS}/addons/MediaCapture");
    let guest = format!("{ONEIOS_GUEST}/addons/MediaCapture");
    cx.mkdir(&base, ROOT, 0o755)?;
    install_binary(cx, &host, &format!("{base}/{name}"), 0o755)?;
    cx.cpush(
        "addon_mounts",
        obj(vec![
            ("source", s(&guest)),
            ("over", s("/System/Library/MediaCapture")),
            ("type", s("bindfs")),
            ("union", Value::Bool(true)),
            ("readonly", Value::Bool(true)),
            ("how", s(tx::CAMERA_PLUGIN_2)),
        ]),
    );
    cx.cset(
        "camera",
        obj(vec![
            ("plugin", s(&format!("/System/Library/MediaCapture/{name}"))),
            ("symbol", s("H9ISPCaptureDeviceCreate")),
            ("kernel", s(tx::CAMERA_PLUGIN_3)),
        ]),
    );
    cx.say("applied", "camera plugin", &format!("{name} in {guest}{}", tx::CAMERA_PLUGIN_4), None);
    Ok(())
}

fn app_cryptex(cx: &mut Cx) -> R<()> {
    // (no --appos: the image set carries the cryptex as its own image, app.img)
    cx.cset(
        "app_cryptex",
        obj(vec![
            ("image", s("app.img")),
            ("mount", s("/private/preboot/Cryptexes/App")),
            ("readonly", Value::Bool(true)),
            ("also", s(tx::APP_CRYPTEX_1)),
        ]),
    );
    cx.say("contract", "App cryptex", tx::APP_CRYPTEX_2, None);
    Ok(())
}

fn staged_apps(cx: &mut Cx) -> R<()> {
    let names: Vec<String> = cx.root.listdir("private/var/staged_system_apps")?.into_iter().filter(|n| n.ends_with(".app")).collect();
    cx.cset(
        "staged_apps",
        obj(vec![("source", s(tx::STAGED_APPS_1)), ("over", s("/Applications")), ("how", s(tx::STAGED_APPS_2))]),
    );
    cx.say(
        "contract",
        "staged apps",
        &format!("{} removable system apps stay in the OS volume; the kernel shows them in /Applications (staged_apps)", names.len()),
        None,
    );
    Ok(())
}

fn fill(v: &toml::Value, build: &str) -> P {
    match v {
        toml::Value::String(x) => P::Str(x.replace("@BUILD@", build)),
        toml::Value::Table(t) => P::Dict(t.iter().map(|(k, v)| (k.clone(), fill(v, build))).collect()),
        other => cfg::tp(other),
    }
}

fn preferences(cx: &mut Cx) -> R<()> {
    let mut off: BTreeSet<String> = cx.o.no_prefs.iter().cloned().collect();
    if !cx.o.lighter_visuals {
        off.insert("visuals".to_string());
    }
    struct Entry {
        owner: (u32, u32),
        mode: u32,
        parent: (u32, u32),
        values: Vec<(String, P)>,
        groups: BTreeSet<String>,
    }
    let mut by_file: std::collections::BTreeMap<String, Entry> = Default::default();
    for p in &cx.prefs {
        if off.contains(&p.group) {
            continue;
        }
        let (path, owner, mode, parent) = match p.user.as_str() {
            "any" => (format!("preferences/{}.plist", p.domain), ROOT, 0o644, ROOT),
            "root" => (format!("root/Library/Preferences/{}.plist", p.domain), ROOT, 0o600, ROOT),
            _ => (format!("mobile/Library/Preferences/{}.plist", p.domain), MOBILE, 0o600, MOBILE),
        };
        let e = by_file.entry(path).or_insert_with(|| Entry { owner, mode, parent, values: Vec::new(), groups: BTreeSet::new() });
        for (k, v) in &p.values {
            let nv = fill(v, &cx.build);
            match e.values.iter_mut().find(|(kk, _)| kk == k) {
                Some(slot) => slot.1 = nv,
                None => e.values.push((k.clone(), nv)),
            }
        }
        e.groups.insert(p.group.clone());
    }
    let mut groups: std::collections::BTreeMap<String, (usize, usize)> = Default::default();
    for (path, e) in &by_file {
        let changed = cx.data.merge_plist(&mut cx.mf, path, &e.values, e.owner, e.mode, true, Some(e.parent))?;
        for g in &e.groups {
            let slot = groups.entry(g.clone()).or_default();
            slot.0 += 1;
            slot.1 += usize::from(!changed.is_empty());
        }
    }
    let all: BTreeSet<String> = cx.prefs.iter().map(|p| p.group.clone()).collect();
    for group in all {
        if off.contains(&group) {
            let note = if group == "visuals" { "not asked for".to_string() } else { format!("--no-{group}") };
            cx.say("off", &format!("preferences: {group}"), &note, None);
        } else {
            let (files, changed) = groups.get(&group).copied().unwrap_or((0, 0));
            cx.say(if changed > 0 { "applied" } else { "kept" }, &format!("preferences: {group}"), &format!("{files} files"), None);
        }
    }
    Ok(())
}

fn data_layout(cx: &mut Cx) -> R<()> {
    let mut made: Vec<String> = Vec::new();
    let mut need = |cx: &mut Cx, path: &str, owner: (u32, u32), mode: u32| -> R<()> {
        if !cx.data.isdir(path)? {
            made.push(path.to_string());
        }
        cx.mkdir(path, owner, mode)
    };
    need(cx, "containers/Bundle", (33, 33), 0o755)?;
    need(cx, "containers/Data/System", ROOT, 0o755)?;
    need(cx, "containers/Shared/SystemGroup", ROOT, 0o755)?;
    need(cx, "containers/Temp", ROOT, 0o755)?;
    need(cx, "keybags", ROOT, 0o700)?;
    need(cx, "mobile/tmp", MOBILE, 0o755)?;
    need(cx, "tmp", ROOT, 0o1777)?;
    need(cx, "run", ROOT, 0o755)?;
    need(cx, "vm", ROOT, 0o755)?;
    for (path, mode) in [("db/diagnostics", 0o751), ("db/uuidtext", 0o755), ("db/diagnostics/timesync", 0o755)] {
        need(cx, path, LOGD, mode)?;
        cx.data.write(&mut cx.mf, &format!("{path}/.migrated"), b"", LOGD, 0o644, None)?;
    }
    let note = if made.is_empty() { "containers, keybags, tmp, vm, logd stores".to_string() } else { format!("made {}", made.join(", ")) };
    cx.say(if made.is_empty() { "kept" } else { "applied" }, "data layout", &note, None);
    let cache = tx::DATA_LAYOUT_1;
    let removed = if cx.data.lexists(cache)? { cx.data.remove(&mut cx.mf, cache)? } else { false };
    cx.say(if removed { "applied" } else { "kept" }, "MobileGestalt cache", if removed { tx::DATA_LAYOUT_2 } else { tx::DATA_LAYOUT_3 }, None);
    Ok(())
}

fn keybag(cx: &mut Cx) -> R<()> {
    if !cx.o.plain_keybag {
        cx.say("off", "systembag.kb", tx::KEYBAG_1, None);
        return Ok(());
    }
    let body = b"<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n<plist version=\"1.0\"><dict><key>KeyBagKeys</key><data>U1dFRVQ=</data></dict></plist>\n";
    cx.mkdir("keybags", ROOT, 0o700)?;
    let changed = cx.write("keybags/systembag.kb", body, ROOT, 0o600)?;
    cx.cpush("notes", s(tx::KEYBAG_2));
    cx.say(if changed { "applied" } else { "kept" }, "systembag.kb", "plain property-list keybag, root 0600", None);
    Ok(())
}

fn feature_flags(cx: &mut Cx) -> R<()> {
    // CoreLocation's automatic cohorts off on the Data volume
    let values = vec![("CLAutoCohort".to_string(), P::dict(vec![("Enabled", P::Bool(false))]))];
    let changed = cx.data.merge_plist(&mut cx.mf, "preferences/FeatureFlags/Domain/CoreLocation.plist", &values, ROOT, 0o644, false, None)?;
    cx.say(if changed.is_empty() { "kept" } else { "applied" }, "CoreLocation flags", "CLAutoCohort off", None);
    cx.say("kept", "ExtensionKit flag", tx::FEATURE_FLAGS_1, None);
    Ok(())
}

fn identity(cx: &mut Cx) -> R<()> {
    let dev = cx.device.table("device").clone();
    cx.cset("device", dev);
    let adt = cx.device.table("adt").clone();
    let g = |k: &str| adt.get(k).cloned().unwrap_or_else(Value::dict);
    let board = cx.device.str_of("device", "board");
    cx.cset(
        "adt",
        obj(vec![
            ("root", g("root")),
            ("chosen", g("chosen")),
            ("product", g("product")),
            ("buttons", g("buttons")),
            (
                "identity_tree",
                s(&format!("the IPSW's DeviceTree for {board}: /product is copied from it (see the device profile)")),
            ),
            ("required", g("required")),
            ("absent", g("absent")),
        ]),
    );
    let disp = cx.device.table("display").clone();
    cx.cset("display", disp);
    let (product, class) = (cx.device.str_of("device", "product"), cx.device.str_of("device", "device_class"));
    cx.say(
        "contract",
        "identity",
        &format!("{product} ({board}), device class {class}: from the device tree the booter builds (adt); nothing in the root holds it"),
        None,
    );
    let pts = match cx.device.table("display").get("points") {
        Some(Value::List(p)) => (p[0].as_int().unwrap_or(0), p[1].as_int().unwrap_or(0)),
        _ => (0, 0),
    };
    let fl = |k: &str| -> String {
        match cx.device.table("display").get(k) {
            Some(Value::Float(f)) => crate::plist::py_float_repr(*f),
            Some(Value::Int(i)) => i.to_string(),
            Some(Value::Str(x)) => x.clone(),
            _ => String::new(),
        }
    };
    let line = format!(
        "{}x{} @{}x ({}x{} points) {}, {} Hz: the framebuffer the booter presents (display)",
        fl("width"),
        fl("height"),
        fl("scale"),
        pts.0,
        pts.1,
        fl("orientation"),
        fl("refresh_hz")
    );
    cx.say("contract", "display", &line, None);
    let target = cx.device.str_of("device", "target_type");
    let jetsam = format!("{}/com.apple.jetsamproperties.{target}.plist", cfg::DAEMONS_DIR);
    if cx.root.exists(&jetsam)? {
        cx.say("kept", "target-type", &format!("{target}: the root has its jetsam properties"), None);
    } else {
        let names: Vec<String> = cx
            .root
            .listdir(cfg::DAEMONS_DIR)?
            .into_iter()
            .filter(|n| n.starts_with("com.apple.jetsamproperties."))
            .map(|n| n["com.apple.jetsamproperties.".len()..n.len() - ".plist".len()].to_string())
            .collect();
        let have = if names.is_empty() { "none".to_string() } else { names.join(", ") };
        cx.say(
            "not-found",
            "target-type",
            &format!("no jetsam properties for {target} in this root (it has: {have}): check target_type in the device profile against the IPSW"),
            None,
        );
    }
    Ok(())
}

fn kernel_features(cx: &mut Cx) -> R<()> {
    let feats: Vec<Value> = tx::FEATURES.iter().map(|(n, u, w)| obj(vec![("name", s(n)), ("unixnu", s(u)), ("what", s(w))])).collect();
    cx.cset("kernel_features", Value::List(feats));
    cx.c("display").set("scale_note", s(tx::KERNEL_FEATURES_14));
    cx.say("contract", "kernel features", &format!("{} things the kernel does for a sealed root (kernel_features)", tx::FEATURES.len()), None);
    Ok(())
}

// ---------------------------------------------------------------------------------------------------- apply

/// What `apply` leaves in OUT: the four JSON files, xnuhost.conf, report.txt (and the text printed).
pub struct Applied {
    pub report: String,
    pub manifest_entries: Vec<Value>,
    pub off: usize,
}

fn dump(v: &Value) -> String {
    format!("{}\n", pyjson::dumps(v, Some(2), true))
}

/// `roottweak apply --layout sealed`: @root the OS volume (read), @data the Data copy (changed), @out the overlay's userland folder.
pub fn apply(root: &dyn OsRoot, data: &Path, out: &Path, config: &Path, o: &Options) -> R<Applied> {
    let device = cfg::device(config, "device-iphone18,2.toml", o.scale)?;
    let daemons = cfg::daemons(config)?;
    let prefs = cfg::prefs(config)?;
    fs::create_dir_all(out).map_err(|e| format!("{}: {e}", out.display()))?;
    let data_tree = Tree::new(data, "data", false)?;
    let mut cx = Cx {
        root,
        data: data_tree,
        mf: Manifest::default(),
        device,
        daemons,
        prefs,
        o: o.clone(),
        results: Vec::new(),
        build: String::new(),
        trusted: Vec::new(),
        contract: vec![
            ("kernel_args".into(), Value::List(vec![])),
            (
                "launch_policy".into(),
                obj(vec![("disable_jobs", Value::List(vec![])), ("service_manager", Value::Null), ("force_enabled", Value::List(vec![]))]),
            ),
            ("addon_mounts".into(), Value::List(vec![])),
            ("notes".into(), Value::List(vec![])),
        ],
        tweak: String::new(),
    };
    type Tw = fn(&mut Cx) -> R<()>;
    let all: [(&str, Tw); 14] = [
        ("version", version),
        ("launchd_jobs", launchd_jobs),
        ("launchd_crash_policy", launchd_crash_policy),
        ("host_services", host_services),
        ("metal_plugin", metal_plugin),
        ("camera_plugin", camera_plugin),
        ("app_cryptex", app_cryptex),
        ("staged_apps", staged_apps),
        ("preferences", preferences),
        ("data_layout", data_layout),
        ("keybag", keybag),
        ("feature_flags", feature_flags),
        ("identity", identity),
        ("kernel_features", kernel_features),
    ];
    for (name, f) in all {
        cx.tweak = name.replace('_', "-");
        cx.data.tweak = Some(cx.tweak.clone());
        f(&mut cx)?;
    }
    let mut lines: Vec<String> = Vec::new();
    for r in &cx.results {
        let g = |k: &str| r.get(k).and_then(Value::as_str).unwrap_or("").to_string();
        lines.push(format!("{:<9} {}: {}", g("state"), g("item"), g("note")));
    }
    let report = format!("roottweak schema {SCHEMA}, layout sealed, build {}\n{}\n", cx.build, lines.join("\n"));
    cx.data.tweak = Some("report".to_string());
    cx.data.write(&mut cx.mf, &format!("{ONEIOS}/roottweak-report.txt"), report.as_bytes(), ROOT, 0o644, None)?;

    let mut contract: Vec<(String, Value)> =
        vec![("schema".into(), Value::Int(SCHEMA)), ("layout".into(), s("sealed")), ("build".into(), s(&cx.build)), ("data_mount".into(), s("/private/var"))];
    contract.extend(cx.contract.iter().cloned());
    let mut cdhashes: Vec<String> = cx.trusted.iter().filter_map(|t| t.get("cdhash").and_then(Value::as_str).map(String::from)).collect();
    cdhashes.sort();
    cdhashes.dedup();
    let trust = obj(vec![
        ("schema", Value::Int(SCHEMA)),
        (
            "what",
            s("CDHashes of OneiOS's own Mach-O files in the guest; add them as one owner module of the trust cache bundle (UniXNU-droidvm ipados27/scripts/build-droidvm-trust.py --owner reads the \"cdhashes\" list)"),
        ),
        ("cdhashes", list_s(&cdhashes)),
        ("files", Value::List(cx.trusted.clone())),
    ]);
    let entries = cx.mf.sorted();
    let outputs: Vec<(&str, Value)> = vec![
        (
            "tweaks.manifest.json",
            obj(vec![
                ("schema", Value::Int(SCHEMA)),
                ("layout", s("sealed")),
                ("volumes", obj(vec![("root", s("the OS volume (/)")), ("data", s("the Data volume (/private/var)"))])),
                ("entries", Value::List(entries.clone())),
            ]),
        ),
        ("boot-contract.json", Value::Dict(contract)),
        ("owner-trust.json", trust),
        ("report.json", obj(vec![("schema", Value::Int(SCHEMA)), ("layout", s("sealed")), ("build", s(&cx.build)), ("results", Value::List(cx.results.clone()))])),
    ];
    for (name, v) in outputs {
        fs::write(out.join(name), dump(&v)).map_err(|e| format!("{}: {e}", out.join(name).display()))?;
    }
    let scale = cx.device.int_of("display", "scale");
    fs::write(out.join("xnuhost.conf"), format!("# written by roottweak: the UI scale this image was made for (2 or 3)\nscale={scale}\n")).map_err(|e| e.to_string())?;
    fs::write(out.join("report.txt"), &report).map_err(|e| e.to_string())?;
    let off = cx
        .results
        .iter()
        .filter(|r| {
            let st = r.get("state").and_then(Value::as_str).unwrap_or("");
            let item = r.get("item").and_then(Value::as_str).unwrap_or("");
            st == "off" || st == "not-found" || item.starts_with("warning")
        })
        .count();
    Ok(Applied { report, manifest_entries: entries, off })
}
