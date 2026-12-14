//! userland/image-hook in Rust (hook API 1): runs the root tweaks on the Data seed and leaves the files of the image set's overlay/.
//! What image-hook does after `roottweak apply`: the first-start unpacker (oneios-seed) goes into the overlay and its CDHash into
//! the owner trust list, the Metal plug-in's build record is checked against that list, the owner rules of the changed Data
//! entries are appended to the owners file, and a summary (hook-info.json) is written.

use crate::rt_cfg as cfg;
use crate::rt_tree::{OsRoot, R};
use crate::rt_tweaks::{self as tw, Options};
use oneios_common::pyjson::{self, Value};
use std::fs;
use std::io::Write;
use std::os::unix::fs::PermissionsExt;
use std::path::{Path, PathBuf};

pub struct HookArgs {
    pub data: PathBuf,
    pub overlay: PathBuf,
    pub owners: PathBuf,
    pub info: PathBuf,
    pub build: String,
    pub helpers: Option<PathBuf>,
    pub metal_plugin: Option<PathBuf>,
    pub camera_plugin: Option<PathBuf>,
    pub scale: Option<i64>,
    /// ONEIOS_ROOTTWEAK_ARGS: "" or --no-awake (and the other `apply` options the image build passes)
    pub roottweak_args: String,
    pub config: PathBuf,
}

fn s(x: &str) -> Value {
    Value::str(x)
}

/// Splits ONEIOS_ROOTTWEAK_ARGS as shlex does for the options the sealed `apply` knows.
fn parse_extra(text: &str, o: &mut Options) -> R<()> {
    let words: Vec<&str> = text.split_whitespace().collect();
    let mut i = 0;
    let take = |i: &mut usize| -> R<String> {
        *i += 1;
        words.get(*i).map(|w| w.to_string()).ok_or_else(|| format!("{}: needs a value", words[*i - 1]))
    };
    while i < words.len() {
        match words[i] {
            "--group" => o.groups.push(take(&mut i)?),
            "--no-group" => o.without_groups.push(take(&mut i)?),
            "--keep" => o.keep.push(take(&mut i)?),
            "--disable" => o.disable.push(take(&mut i)?),
            "--no-setup" => o.no_prefs.push("setup".into()),
            "--no-migration" => o.no_prefs.push("migration".into()),
            "--no-watchdogs" => o.no_prefs.push("watchdogs".into()),
            "--no-awake" => o.no_prefs.push("awake".into()),
            "--no-coreanimation" => o.no_prefs.push("coreanimation".into()),
            "--no-dictation" => o.no_prefs.push("dictation".into()),
            "--lighter-visuals" => o.lighter_visuals = true,
            "--plain-keybag" => o.plain_keybag = true,
            "--any-version" => o.any_version = true,
            "--metal-plugin-unchecked" => o.metal_plugin_unchecked = true,
            "--metal-client" => o.metal_clients.push(take(&mut i)?),
            other => return Err(format!("roottweak apply: {other} is not an option this port knows")),
        }
        i += 1;
    }
    Ok(())
}

fn dump(v: &Value) -> String {
    format!("{}\n", pyjson::dumps(v, Some(2), true))
}

/// image-hook's main. Returns the report text `roottweak apply` printed.
pub fn run(root: &dyn OsRoot, a: &HookArgs) -> R<String> {
    let out = a.overlay.join("userland");
    let mut o = Options { build: Some(a.build.clone()).filter(|b| !b.is_empty()), scale: a.scale, ..Default::default() };
    if let Some(h) = &a.helpers {
        if h.is_dir() {
            o.helpers = Some(h.clone());
        }
    }
    if let Some(m) = &a.metal_plugin {
        if m.is_dir() {
            o.metal_plugin = Some(m.clone());
        }
    }
    if let Some(c) = &a.camera_plugin {
        if c.join("H9ISP.mediacapture").is_file() {
            o.camera_plugin = Some(c.clone());
        }
    }
    parse_extra(&a.roottweak_args, &mut o)?;
    let applied = tw::apply(root, &a.data, &out, &a.config, &o).map_err(|e| format!("roottweak: {e}"))?;

    // The first-start unpacker runs before the Data volume exists, so it cannot be in the seed: it goes into the overlay for
    // xnuhost to hand to the guest, and its CDHash into the owner trust list.
    let seed_tool = a.helpers.clone().map(|h| h.join("oneios-seed")).filter(|p| p.is_file());
    let mut first_start: Option<&str> = None;
    if let Some(tool) = &seed_tool {
        let binary = fs::read(tool).map_err(|e| e.to_string())?;
        let slices = cfg::describe(&binary).map_err(|e| format!("image-hook: {}: {e}; the guest runs only signed code", tool.display()))?;
        fs::create_dir_all(out.join("bin")).map_err(|e| e.to_string())?;
        fs::write(out.join("bin/oneios-seed"), &binary).map_err(|e| e.to_string())?;
        fs::set_permissions(out.join("bin/oneios-seed"), fs::Permissions::from_mode(0o755)).map_err(|e| e.to_string())?;
        let mut trust = pyjson::load(out.join("owner-trust.json")).map_err(|e| e.to_string())?;
        let mut files: Vec<Value> = trust.get("files").and_then(Value::as_list).map(|l| l.to_vec()).unwrap_or_default();
        for sl in &slices {
            files.push(Value::Dict(vec![
                ("path".into(), s("overlay/userland/bin/oneios-seed")),
                ("cdhash".into(), s(&sl.cdhash)),
                ("hash".into(), s(&sl.hash)),
                ("identifier".into(), s(&sl.identifier)),
                ("arch".into(), s(&sl.arch)),
                ("page_size".into(), Value::from(sl.page_size)),
                ("adhoc".into(), Value::Bool(sl.adhoc)),
                ("warnings".into(), Value::List(vec![])),
            ]));
        }
        let mut cd: Vec<String> = files.iter().filter_map(|t| t.get("cdhash").and_then(Value::as_str).map(String::from)).collect();
        cd.sort();
        cd.dedup();
        trust.set("files", Value::List(files));
        trust.set("cdhashes", Value::List(cd.iter().map(|c| s(c)).collect()));
        fs::write(out.join("owner-trust.json"), dump(&trust)).map_err(|e| e.to_string())?;
        first_start = Some("overlay/userland/bin/oneios-seed");
    }

    // The plug-in's build record: when the bundle was placed, the trust list must hold exactly those CDHashes.
    let mut metal: Option<Value> = None;
    if let Some(plugin) = &a.metal_plugin {
        let pn = plugin.to_string_lossy().trim_end_matches('/').to_string();
        if let Some(stem) = pn.strip_suffix(".bundle") {
            let record = PathBuf::from(format!("{stem}.build.json"));
            if record.is_file() {
                let built = pyjson::load(&record).map_err(|e| e.to_string())?;
                let trust = pyjson::load(out.join("owner-trust.json")).map_err(|e| e.to_string())?;
                let contract = pyjson::load(out.join("boot-contract.json")).map_err(|e| e.to_string())?;
                let placed = contract.get("metal").is_some();
                let names = |v: &Value, k: &str| -> Vec<String> { v.get(k).and_then(Value::as_list).map(|l| l.iter().filter_map(|x| x.as_str().map(String::from)).collect()).unwrap_or_default() };
                if placed {
                    let have = names(&trust, "cdhashes");
                    let mut missing: Vec<String> = names(&built, "cdhashes").into_iter().filter(|c| !have.contains(c)).collect();
                    missing.sort();
                    missing.dedup();
                    if !missing.is_empty() {
                        return Err(format!(
                            "image-hook: {} lists CDHashes the placed bundle does not have ({}): the bundle changed after it was built; run userland/metal/build.sh again",
                            record.display(),
                            missing.join(", ")
                        ));
                    }
                }
                let sdk = built.get("sdk").and_then(|v| v.get("version")).cloned().unwrap_or(Value::Null);
                metal = Some(Value::Dict(vec![
                    ("placed".into(), Value::Bool(placed)),
                    ("target".into(), built.get("target").cloned().unwrap_or(Value::Null)),
                    ("cdhashes".into(), built.get("cdhashes").cloned().unwrap_or(Value::Null)),
                    ("sdk".into(), sdk),
                    ("record".into(), s(&record.file_name().unwrap().to_string_lossy())),
                ]));
            }
        }
    }

    // the owner rules of what the tweaks changed on the Data volume (one line each)
    let mut f = fs::OpenOptions::new().append(true).create(true).open(&a.owners).map_err(|e| e.to_string())?;
    for e in &applied.manifest_entries {
        if e.get("volume").and_then(Value::as_str) == Some("data") && e.get("uid").is_some() {
            let path = e.get("path").and_then(Value::as_str).unwrap_or("");
            let mode = e.get("mode").and_then(Value::as_str).unwrap_or("-");
            writeln!(f, "{path}\t{}\t{}\t{mode}", e.get("uid").and_then(Value::as_int).unwrap_or(0), e.get("gid").and_then(Value::as_int).unwrap_or(0)).map_err(|e| e.to_string())?;
        }
    }

    let report = pyjson::load(out.join("report.json")).map_err(|e| e.to_string())?;
    let contract = pyjson::load(out.join("boot-contract.json")).map_err(|e| e.to_string())?;
    let trust = pyjson::load(out.join("owner-trust.json")).map_err(|e| e.to_string())?;
    let results: Vec<Value> = report.get("results").and_then(Value::as_list).map(|l| l.to_vec()).unwrap_or_default();
    let state = |r: &Value| r.get("state").and_then(Value::as_str).unwrap_or("").to_string();
    let g = |r: &Value, k: &str| r.get(k).and_then(Value::as_str).unwrap_or("").to_string();
    let info = Value::Dict(vec![
        ("tool".into(), s("userland/roottweak")),
        ("schema".into(), Value::Int(1)),
        ("layout".into(), s("sealed")),
        ("build".into(), report.get("build").cloned().unwrap_or(Value::Null)),
        ("contract".into(), s("overlay/userland/boot-contract.json")),
        ("owner_trust".into(), s("overlay/userland/owner-trust.json")),
        ("first_start_unpacker".into(), first_start.map(s).unwrap_or(Value::Null)),
        (
            "disabled_jobs".into(),
            Value::from(contract.get("launch_policy").and_then(|l| l.get("disable_jobs")).and_then(Value::as_list).map(|l| l.len()).unwrap_or(0)),
        ),
        ("owner_cdhashes".into(), Value::from(trust.get("cdhashes").and_then(Value::as_list).map(|l| l.len()).unwrap_or(0))),
        ("metal_plugin".into(), metal.unwrap_or(Value::Null)),
        ("off".into(), Value::List(results.iter().filter(|r| state(r) == "off").map(|r| Value::str(format!("{}: {}", g(r, "item"), g(r, "note")))).collect())),
        ("not_found".into(), Value::List(results.iter().filter(|r| state(r) == "not-found").map(|r| Value::str(g(r, "item"))).collect())),
    ]);
    fs::write(&a.info, pyjson::dumps(&info, Some(2), false)).map_err(|e| e.to_string())?;
    let _ = Path::new("");
    let mut text = applied.report;
    if applied.off > 0 {
        text.push_str(&format!("\n{} items are off, not found or warnings: read them above.\n", applied.off));
    }
    Ok(text)
}
