//! The macOS seed job on the phone, without a helper VM: setup/phone/jobs/hostedmac-seed.sh step for step and line for line.
//!
//! In: os.img (the OS volume's raw APFS container) and account.json. Out, in WORK (the app's seedwork folder): data.seed,
//! seed.json, sums.txt, the files HostedSeedJob.verifyOut reads. The steps: read the OS volume's records (no mount), copy
//! System/Library/Templates/Data out of it (apfscopy.rs: tree-copy), pack the copy as a deterministic pax tar (the image tool's
//! `seed-pack`, run as a child of this binary), check the plain seed against the pin, make the final seed for the account
//! (macseed.rs: setup_seed.py), hash it.
//!
//! Exit codes (as the script's): 3 = an input is not what the pins say (the OS volume, the entries, the plain seed, an account name
//! macOS has); 2 = the job is not set up right (a placeholder, account.json); 4 = reading, copying or packing failed, 5 = the account's
//! seed failed, 6 = an output is wrong. Every failure first prints one line "ASOFT: hostedmac-fail STAGE: WHY"; nothing of the account
//! file is printed or written to seed.json and sums.txt.

use crate::apfscopy;
use crate::kernel::{out, sha256_file, spawn_logged};
use crate::macseed;
use clap::Args as ClapArgs;
use oneios_common::pyjson::{self, Value};
use oneios_image::apfs::ApfsTree;
use std::fs;
use std::io::Read;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Instant;

const DATA: &str = "System/Library/Templates/Data";

#[derive(ClapArgs, Debug)]
pub struct Args {
    /// The job's name in its console lines (hostedmac)
    #[arg(long)]
    pub tag: String,
    #[arg(long)]
    pub build: String,
    /// The OS version the pins name (27.2.1)
    #[arg(long)]
    pub version: String,
    /// The profile's [data] epoch
    #[arg(long)]
    pub epoch: i64,
    /// What tree-copy must report (19289)
    #[arg(long)]
    pub entries: usize,
    /// The plain seed's SHA-256 (69ac5b88...)
    #[arg(long)]
    pub plain_sha: String,
    /// os.img
    #[arg(long)]
    pub os: PathBuf,
    /// account.json
    #[arg(long)]
    pub account: PathBuf,
    /// The folder the job works and answers in (made if needed; what an earlier run left of its files goes first)
    #[arg(long)]
    pub work: PathBuf,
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

fn is_build(s: &str) -> bool {
    let b = s.as_bytes();
    let mut i = 0;
    while i < b.len() && b[i].is_ascii_digit() {
        i += 1;
    }
    if i == 0 || i >= b.len() || !b[i].is_ascii_uppercase() {
        return false;
    }
    i += 1;
    let j = i;
    while i < b.len() && b[i].is_ascii_digit() {
        i += 1;
    }
    if i == j {
        return false;
    }
    if i < b.len() && b[i].is_ascii_lowercase() {
        i += 1;
    }
    i == b.len()
}

/// The ProductVersion and ProductBuildVersion of a SystemVersion.plist (XML or binary), as "27.2.1 26B131", or why not.
fn system_version(data: &[u8]) -> String {
    if data.starts_with(b"bplist") {
        return match crate::plist::parse_binary(data) {
            Ok(p) => {
                let g = |k: &str| match p.get(k) {
                    Some(crate::plist::P::Str(s)) => s.clone(),
                    _ => "?".to_string(),
                };
                format!("{} {}", g("ProductVersion"), g("ProductBuildVersion"))
            }
            Err(_) => "unreadable Error".into(),
        };
    }
    let text = String::from_utf8_lossy(data);
    let get = |key: &str| -> String {
        let k = format!("<key>{key}</key>");
        text.find(&k)
            .and_then(|at| {
                let rest = &text[at + k.len()..];
                let s = rest.find("<string>")? + "<string>".len();
                let e = rest[s..].find("</string>")?;
                // (the keys come one after the other: the string must be the next element)
                if rest[..s - "<string>".len()].contains("<key>") {
                    return None;
                }
                Some(rest[s..s + e].to_string())
            })
            .unwrap_or_else(|| "?".to_string())
    };
    if !text.contains("<plist") {
        return "unreadable Error".into();
    }
    format!("{} {}", get("ProductVersion"), get("ProductBuildVersion"))
}

pub fn main_mac(a: Args) -> i32 {
    let mut j = Job { tag: a.tag.clone(), stage: "start".into(), started: Instant::now(), last: 0 };
    run(&mut j, &a);
    0
}

fn run(j: &mut Job, a: &Args) {
    let tag = a.tag.clone();
    let me = std::env::current_exe().unwrap_or_else(|_| PathBuf::from("/proc/self/exe"));
    let sw = &a.work;
    let w = |n: &str| sw.join(n);

    // ---- the job itself: placeholders, tools
    j.stage = "inputs".into();
    j.progress(1, "Checking the inputs");
    if !is_build(&a.build) {
        j.die(2, &format!("build '{}' is not a build number", a.build));
    }
    if a.plain_sha.len() != 64 || !a.plain_sha.bytes().all(|c| c.is_ascii_digit() || (b'a'..=b'f').contains(&c)) {
        j.die(2, "plain seed sha256 is not a sha256");
    }
    out(&format!("ASOFT: {tag} setup tool asoft-setup (OneiOS's image code and our own, in this binary; no helper VM)"));
    // the form of the account, before the half minute of copying (the reason it prints holds no value of the file)
    if !a.account.is_file() || fs::metadata(&a.account).map(|m| m.len() == 0).unwrap_or(true) {
        j.die(2, "no account.json");
    }
    let account = match macseed::read_account(&a.account) {
        Ok(x) => x,
        Err(r) => j.die(if r.code == 3 { 3 } else { 2 }, &r.why),
    };
    let mut head = [0u8; 36];
    if !a.os.exists() {
        j.die(2, "no os.img");
    }
    if fs::File::open(&a.os).and_then(|mut f| f.read_exact(&mut head)).is_err() || &head[32..36] != b"NXSB" {
        j.die(3, "os.img is not an APFS container");
    }
    j.timing("inputs");

    // ---- the OS volume, read-only, from its records
    j.stage = "mount".into();
    j.progress(4, "Opening the macOS volume");
    let os = a.os.to_string_lossy().into_owned();
    let tree = match ApfsTree::open_volume(&os, 0, false) {
        Ok(t) => t,
        Err(e) => j.die(4, &format!("the OS volume cannot be opened ({e})")),
    };
    let vers = match tree.find("System/Library/CoreServices/SystemVersion.plist") {
        Ok(Some(id)) => match tree.read_file(id) {
            Ok(d) => system_version(&d),
            Err(_) => "unreadable Error".into(),
        },
        _ => "unreadable Error".into(),
    };
    let want = format!("{} {}", a.version, a.build);
    if vers != want {
        j.die(3, &format!("os.img is '{}', the pins say '{}'", vers, want));
    }
    match tree.find(&format!("{DATA}/private/var")) {
        Ok(Some(_)) => {}
        _ => j.die(3, &format!("os.img has no {DATA}/private/var: it is not the macOS {} OS volume", a.version)),
    }
    drop(tree);
    out(&format!("ASOFT: {tag} os.img is macOS {vers}"));
    j.timing("mount");

    // ---- start clean (a work folder may hold an earlier run's files)
    j.stage = "clean".into();
    if fs::create_dir_all(sw).is_err() {
        j.die(2, "the work folder cannot be made");
    }
    for f in ["data", "data.meta.json", "plain.seed", "data.seed", "seed.json", "sums.txt", "plain.json", "owners.tsv", "setup-seed.json", "seed-pack.log"] {
        let p = w(f);
        if p.is_dir() {
            let _ = fs::remove_dir_all(&p);
        } else {
            let _ = fs::remove_file(&p);
        }
    }

    // ---- 1. the copy of the Data template
    j.stage = "tree-copy".into();
    j.progress(8, "Copying macOS's Data template");
    let last_pct = std::sync::atomic::AtomicU64::new(8);
    let copied = apfscopy::tree_copy(&os, 0, DATA, &w("data").to_string_lossy(), &w("data.meta.json").to_string_lossy(), &|bytes| {
        let pct = (8 + bytes.min(1_140_000_000) * (45 - 8) / 1_140_000_000).min(45);
        if pct > last_pct.fetch_max(pct, Ordering::Relaxed) {
            out(&format!("ASOFT: progress {} Copying macOS's Data template ({} MB so far)", pct, bytes / 1048576));
        }
    });
    let copied = match copied {
        Ok(d) => d,
        Err(e) => j.die(4, &format!("tree-copy of {DATA} failed ({e})")),
    };
    let said = format!(
        "copied {} entries{}",
        copied.entries,
        if copied.skipped.is_empty() { String::new() } else { format!(", skipped {} special files", copied.skipped.len()) }
    );
    out(&said);
    if said != format!("copied {} entries", a.entries) {
        j.die(3, &format!("tree-copy said '{}', the pins say 'copied {} entries'", said, a.entries));
    }
    j.timing("tree-copy");

    // ---- 2. the plain seed
    j.stage = "seed-pack".into();
    j.progress(46, "Packing the Data seed");
    // no owner rules (build.sh's owners.tsv is empty without a hook); the file is there as it is for the PC build
    let _ = fs::write(w("owners.tsv"), b"");
    let done = AtomicBool::new(false);
    let plain_path = w("plain.seed");
    let rc = std::thread::scope(|s| {
        let watch = s.spawn(|| {
            let mut slept = 0;
            while !done.load(Ordering::Relaxed) {
                std::thread::sleep(std::time::Duration::from_millis(250));
                slept += 250;
                if slept % 5000 != 0 {
                    continue;
                }
                if let Ok(m) = fs::metadata(&plain_path) {
                    let pct = (46 + m.len().min(1_138_073_600) * (70 - 46) / 1_138_073_600).min(70);
                    out(&format!("ASOFT: progress {} Packing the Data seed ({} MB so far)", pct, m.len() / 1048576));
                }
            }
        });
        let rc = spawn_logged(
            &me,
            &[
                "image".into(),
                "seed-pack".into(),
                w("data").to_string_lossy().into_owned(),
                w("data.meta.json").to_string_lossy().into_owned(),
                plain_path.to_string_lossy().into_owned(),
                "--epoch".into(),
                a.epoch.to_string(),
                "--owners".into(),
                w("owners.tsv").to_string_lossy().into_owned(),
            ],
            &w("plain.json"),
        );
        done.store(true, Ordering::Relaxed);
        let _ = watch.join();
        rc
    });
    if !matches!(rc, Ok(0)) {
        let text = fs::read_to_string(w("plain.json")).unwrap_or_default();
        for l in text.lines().rev().take(6).collect::<Vec<_>>().into_iter().rev() {
            out(&format!("ASOFT: {tag}-log {l}"));
        }
        j.die(4, "seed-pack failed");
    }
    let pj = fs::read_to_string(w("plain.json")).unwrap_or_default();
    out(pj.trim_end());
    if fs::metadata(&plain_path).map(|m| m.len() == 0).unwrap_or(true) {
        j.die(6, "seed-pack made no plain seed");
    }
    if !pj.contains(&format!("\"entries\": {}, \"added\": 0, \"changed\": 0", a.entries)) {
        j.die(6, &format!("seed-pack did not pack the {} entries of the copy as they are", a.entries));
    }
    let _ = fs::remove_dir_all(w("data"));
    let _ = fs::remove_file(w("data.meta.json"));
    let _ = fs::remove_file(w("owners.tsv"));
    let plain = sha256_file(&plain_path).unwrap_or_default();
    out(&format!("ASOFT: {tag} plain seed {} bytes, sha256 {plain}", fs::metadata(&plain_path).map(|m| m.len()).unwrap_or(0)));
    if plain != a.plain_sha {
        j.die(3, &format!("the plain seed is {}, the pins say {}", plain, a.plain_sha));
    }
    j.timing("seed-pack");

    // ---- 3. the final seed: the first-boot setup skipped, the local account
    j.stage = "setup-seed".into();
    j.progress(80, "Making the Data seed for the account");
    let made = match macseed::make_seed(&plain_path, &w("data.seed"), &account, a.epoch, &mut |_| {}) {
        Ok(m) => m,
        Err(r) if r.code == 3 => j.die(3, "the account name is one the template or macOS has"),
        Err(r) => {
            eprintln!("setup_seed: {}", r.why);
            j.die(5, &format!("setup_seed.py failed (exit {})", r.code))
        }
    };
    let _ = fs::remove_file(&plain_path);
    let _ = fs::remove_file(w("plain.json"));
    out(&made.json());
    // seed.json as seed-pack writes it, with the account step's counts (what the manifest lists for the seed)
    if made.entries != a.entries + made.added || made.added == 0 || made.changed == 0 || made.size % 512 != 0 {
        j.die(6, "the answer of setup_seed.py is not what it should be");
    }
    if fs::metadata(w("data.seed")).map(|m| m.len()).unwrap_or(0) != made.size {
        j.die(6, "the answer of setup_seed.py is not what it should be");
    }
    let seed_json = pyjson::dumps(
        &Value::Dict(vec![
            ("format".into(), Value::str("tar")),
            ("root".into(), Value::str("/private/var")),
            ("entries".into(), Value::from(made.entries)),
            ("added".into(), Value::from(made.added)),
            ("changed".into(), Value::from(made.changed)),
        ]),
        None,
        false,
    );
    let _ = fs::write(w("seed.json"), format!("{seed_json}\n"));
    out(&seed_json);
    j.timing("setup-seed");

    // ---- 4. what the runner checks after the unpack
    j.stage = "sums".into();
    j.progress(90, "Hashing the seed");
    let sum = sha256_file(&w("data.seed")).unwrap_or_default();
    if sum != made.sha256 {
        j.die(6, "data.seed is not the file setup_seed.py hashed while it wrote it");
    }
    let sums = format!("{sum}  data.seed\n");
    let _ = fs::write(w("sums.txt"), &sums);
    print!("{sums}");
    j.timing("sums");
    j.stage = "done".into();
    j.progress(100, "Done");
    out(&format!("ASOFT: {tag} ok: data.seed {} bytes, {}, {}", made.size, &sum[..16], seed_json));
}
