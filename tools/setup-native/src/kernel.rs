//! The kernel job on the phone, without a helper VM: what setup/phone/jobs/hosted27-kernel.sh (and hostedmac-, hosted16-,
//! hostedwatch-kernel.sh, which differ from it in four names only) did in the VM, step for step and line for line.
//!
//! In: the IM4P of Apple's kernelcache, the unpacked kernel kit (bin/ is not needed: the steps are this binary's own `prelink` and
//! `image` subcommands, the same code as the kit's oneios-tool) and the kit's `sha256  path` list.
//! Out, in WORK: kernel.kc, kernel.kc.hashes, kernel.kc.binds.summary (the audit's counts) and sums.txt (sha256sum's lines for those
//! three), the files the app's HostedKernelJob.verifyOut reads, and the console lines it reads, unchanged:
//!   ASOFT: progress N TEXT        the setup screen
//!   ASOFT: TAG-time STAGE N s     timings
//!   ASOFT: TAG-fail STAGE: WHY    the one line a failure prints first
//! Exit codes: 3 = an input is not what the pins say, 2 = the job is not set up right, 4 = a prelink step failed, 6 = an output
//! is wrong; another number is a step's own.
//!
//! A step is a child process of this binary (`asoft-setup prelink NAME ...`, output into WORK/prelink.log), as the script ran
//! oneios-tool: the memory of a step goes back to the phone when it ends, and a child asks Linux to be killed with its parent
//! (PR_SET_PDEATHSIG), so a job the app stops leaves nothing running.

use clap::Args as ClapArgs;
use sha2::{Digest, Sha256};
use std::fs::{self, File, OpenOptions};
use std::io::{Read, Write};
use std::os::unix::process::CommandExt;
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};
use std::time::Instant;

#[derive(ClapArgs, Debug)]
pub struct Args {
    /// The job's name in its console lines: hosted27, hostedmac, hosted16, hostedwatch
    #[arg(long)]
    tag: String,
    /// The build number (24A446, 26B131)
    #[arg(long)]
    build: String,
    /// The decoded kernelcache's SHA-256 the setup pins
    #[arg(long)]
    kc_sha: String,
    /// The unpacked kernel kit
    #[arg(long)]
    kit: PathBuf,
    /// The kit's `sha256  path` list, checked before anything runs
    #[arg(long)]
    kit_sums: PathBuf,
    /// The kernelcache's IM4P
    #[arg(long)]
    im4p: PathBuf,
    /// The folder the job works and answers in (emptied first)
    #[arg(long)]
    work: PathBuf,
    /// The kernel profile, under the kit
    #[arg(long)]
    profile: String,
    /// Our reviewed-records file, under the kit's oneios/kernel/prelink
    #[arg(long)]
    reviewed: String,
    /// lead, user: folders under oneios/kernel/prelink whose reviewed-*-BUILD-*.json files are merged in (as the iOS scripts do)
    #[arg(long, value_delimiter = ',')]
    reviewed_dirs: Vec<String>,
}

struct Job {
    a: Args,
    stage: String,
    started: Instant,
    last: u64,
    me: PathBuf,
    log: PathBuf,
}

pub fn out(line: &str) {
    let so = std::io::stdout();
    let mut l = so.lock();
    let _ = writeln!(l, "{}", line);
    let _ = l.flush();
}

impl Job {
    fn die(&self, code: i32, why: &str) -> ! {
        out(&format!("ASOFT: {}-fail {}: {}", self.a.tag, self.stage, why));
        std::process::exit(code);
    }

    fn progress(&self, pct: u32, text: &str) {
        out(&format!("ASOFT: progress {} {}", pct, text));
    }

    fn timing(&mut self, name: &str) {
        let now = self.started.elapsed().as_secs();
        out(&format!("ASOFT: {}-time {} {} s", self.a.tag, name, now - self.last));
        self.last = now;
    }

    fn kit(&self, rel: &str) -> PathBuf {
        self.a.kit.join(rel)
    }

    /// One `prelink NAME ARGS...` step, its output kept in the log (shown, the last 12 lines, only on a failure).
    fn step(&self, name: &str, args: &[String]) {
        if let Ok(mut f) = OpenOptions::new().append(true).open(&self.log) {
            let _ = writeln!(f, "== prelink {}", name);
        }
        let mut all = vec!["prelink".to_string(), name.to_string()];
        all.extend(args.iter().cloned());
        match self.run_logged(&all, &self.log) {
            Ok(0) => {}
            Ok(rc) => {
                self.show_tail(&self.log);
                self.die(4, &format!("prelink {} failed (exit {})", name, rc));
            }
            Err(e) => {
                self.show_tail(&self.log);
                self.die(4, &format!("prelink {} failed ({})", name, e));
            }
        }
    }

    fn show_tail(&self, log: &Path) {
        let text = fs::read(log).map(|b| String::from_utf8_lossy(&b).into_owned()).unwrap_or_default();
        let lines: Vec<&str> = text.lines().collect();
        let from = lines.len().saturating_sub(12);
        for l in &lines[from..] {
            out(&format!("ASOFT: {}-log {}", self.a.tag, l));
        }
    }

    fn run_logged(&self, args: &[String], log: &Path) -> std::io::Result<i32> {
        spawn_logged(&self.me, args, log)
    }

    fn run_stdout(&self, args: &[String]) -> Option<String> {
        spawn_stdout(&self.me, args)
    }
}

/// Runs this binary again with @args, stdout and stderr appended to @log; the exit status (a signal is 128 + its number).
/// The child asks Linux to be killed with this process (the app stopped the job).
pub fn spawn_logged(me: &Path, args: &[String], log: &Path) -> std::io::Result<i32> {
    let f = OpenOptions::new().create(true).append(true).open(log)?;
    let g = f.try_clone()?;
    let mut c = Command::new(me);
    c.args(args).stdin(Stdio::null()).stdout(Stdio::from(f)).stderr(Stdio::from(g));
    unsafe {
        c.pre_exec(|| {
            libc::prctl(libc::PR_SET_PDEATHSIG, libc::SIGKILL as libc::c_ulong);
            if libc::getppid() == 1 {
                libc::_exit(137);
            }
            Ok(())
        });
    }
    let st = c.status()?;
    use std::os::unix::process::ExitStatusExt;
    Ok(st.code().unwrap_or_else(|| 128 + st.signal().unwrap_or(0)))
}

/// The stdout of this binary run with @args (a short one), or None when it failed.
pub fn spawn_stdout(me: &Path, args: &[String]) -> Option<String> {
    let mut c = Command::new(me);
    c.args(args).stdin(Stdio::null()).stderr(Stdio::null());
    unsafe {
        c.pre_exec(|| {
            libc::prctl(libc::PR_SET_PDEATHSIG, libc::SIGKILL as libc::c_ulong);
            Ok(())
        });
    }
    let o = c.output().ok()?;
    if !o.status.success() {
        return None;
    }
    Some(String::from_utf8_lossy(&o.stdout).into_owned())
}

pub fn sha256_file(p: &Path) -> std::io::Result<String> {
    let mut f = File::open(p)?;
    let mut h = Sha256::new();
    let mut buf = vec![0u8; 1 << 20];
    loop {
        let n = f.read(&mut buf)?;
        if n == 0 {
            break;
        }
        h.update(&buf[..n]);
    }
    Ok(hex_of(&h.finalize()))
}

pub fn hex_of(b: &[u8]) -> String {
    let mut s = String::with_capacity(b.len() * 2);
    for x in b {
        s.push_str(&format!("{:02x}", x));
    }
    s
}

fn is_hex64(s: &str) -> bool {
    s.len() == 64 && s.bytes().all(|c| c.is_ascii_digit() || (b'a'..=b'f').contains(&c))
}

pub fn is_build_number(s: &str) -> bool {
    is_build(s)
}

/// BUILD as the script's `^[0-9]+[A-Z][0-9]+[a-z]?$`.
fn is_build(s: &str) -> bool {
    let b = s.as_bytes();
    let mut i = 0;
    let digits = |i: &mut usize| {
        let s0 = *i;
        while *i < b.len() && b[*i].is_ascii_digit() {
            *i += 1;
        }
        *i > s0
    };
    if !digits(&mut i) || i >= b.len() || !b[i].is_ascii_uppercase() {
        return false;
    }
    i += 1;
    if !digits(&mut i) {
        return false;
    }
    if i < b.len() && b[i].is_ascii_lowercase() {
        i += 1;
    }
    i == b.len()
}

/// `sha256sum -c --quiet`: every line's file has that SHA-256 (a file that is not there is a mismatch too). Returns the line count.
fn check_sums(kit: &Path, sums: &str) -> Result<usize, String> {
    let mut n = 0;
    for line in sums.lines() {
        if line.is_empty() {
            continue;
        }
        let (h, p) = match line.split_once("  ") {
            Some(x) => x,
            None => return Err(format!("a line of kit.sums is not \"sha256  path\": {}", line)),
        };
        if p.starts_with('/') || p.split('/').any(|c| c == "..") {
            return Err(format!("kit.sums names a path outside the kit: {}", p));
        }
        n += 1;
        match sha256_file(&kit.join(p)) {
            Ok(g) if g == h => {}
            _ => return Err(format!("{} is not what kit.sums says", p)),
        }
    }
    Ok(n)
}

/// The members of the audit report's "counts" object, as the script's tr/grep/sed made them: whitespace out, the first
/// `"counts":{...}` and what is inside the braces.
fn audit_counts(report: &[u8]) -> Option<String> {
    let flat: Vec<u8> = report.iter().copied().filter(|&c| c != b'\n' && c != b' ').collect();
    let key = b"\"counts\":{";
    let at = flat.windows(key.len()).position(|w| w == key)?;
    let rest = &flat[at + key.len()..];
    let end = rest.iter().position(|&c| c == b'}')?;
    // (grep -o '"counts":{[^}]*}' needs no { inside; the script's pattern is [^}]*, so anything but } is inside)
    String::from_utf8(rest[..end].to_vec()).ok()
}

fn rm_contents(dir: &Path) {
    if let Ok(rd) = fs::read_dir(dir) {
        for e in rd.flatten() {
            let p = e.path();
            if p.is_dir() {
                let _ = fs::remove_dir_all(&p);
            } else {
                let _ = fs::remove_file(&p);
            }
        }
    }
}

pub fn main(a: Args) -> i32 {
    let me = std::env::current_exe().unwrap_or_else(|_| PathBuf::from("/proc/self/exe"));
    let log = a.work.join("prelink.log");
    let mut j = Job { a, stage: "start".into(), started: Instant::now(), last: 0, me, log };
    run(&mut j);
    0
}

fn s(p: &Path) -> String {
    p.to_string_lossy().into_owned()
}

fn run(j: &mut Job) {
    let tag = j.a.tag.clone();
    let build = j.a.build.clone();

    // ---- the job itself: placeholders, tools, kit
    j.stage = "inputs".into();
    j.progress(1, "Checking the inputs");
    if !is_build(&build) {
        j.die(2, &format!("build '{}' is not a build number", build));
    }
    if !is_hex64(&j.a.kc_sha) {
        j.die(2, &format!("kernelcache sha256 '{}' is not a sha256", j.a.kc_sha));
    }
    let pre = format!("oneios/kernel/prelink");
    let xp = "oneios/external/XnuPrelink";
    let mut need: Vec<String> = vec![
        "kernel/xnu.macho".into(),
        format!("{}/pairs-{}.json", pre, build),
        format!("{}/stubs-{}.json", pre, build),
        format!("{}/{}", pre, j.a.reviewed),
        j.a.profile.clone(),
    ];
    for f in ["fileset_match.py", "kc_image.py", "fileset_shape.py"] {
        need.push(format!("{}/{}", xp, f));
    }
    for f in &need {
        if !j.kit(f).is_file() {
            j.die(2, &format!("the kit has no {}", f));
        }
    }
    if !j.a.im4p.is_file() {
        j.die(2, "no inputs/kernelcache.im4p");
    }
    // the kit is what the pins say, or what runs from it (and every file the prelink reads) is not trusted
    let sums = match fs::read_to_string(&j.a.kit_sums) {
        Ok(t) => t,
        Err(_) => j.die(2, "no kit.sums: the job does not run a kit it cannot check"),
    };
    let nfiles = match check_sums(&j.a.kit, &sums) {
        Ok(n) => n,
        Err(_) => j.die(3, "a kit file is not what kit.sums says"),
    };
    out(&format!("ASOFT: {} kit checked against kit.sums ({} files)", tag, nfiles));
    if fs::create_dir_all(&j.a.work).is_err() {
        j.die(2, "the work folder cannot be made");
    }
    rm_contents(&j.a.work);
    if fs::write(&j.log, b"").is_err() {
        j.die(2, "the work folder cannot be written");
    }
    let xnu_sha = sha256_file(&j.kit("kernel/xnu.macho")).unwrap_or_default();
    out(&format!("ASOFT: {} kernel tool asoft-setup (OneiOS's prelink and image code, in this binary), xnu.macho sha256 {}", tag, &xnu_sha[..16.min(xnu_sha.len())]));
    j.timing("inputs");

    let kw = j.a.work.clone();
    let w = |n: &str| s(&kw.join(n));

    // ---- 1. the kernelcache: the IM4P's payload (LZFSE), pinned by the profile
    j.stage = "kernelcache".into();
    j.progress(4, "Decoding Apple's kernelcache");
    let cache = kw.join("kernelcache.macho");
    let im4p_log = kw.join("im4p.log");
    let rc = j.run_logged(&["image".into(), "im4p".into(), s(&j.a.im4p), s(&cache)], &im4p_log);
    if !matches!(rc, Ok(0)) {
        j.show_tail(&im4p_log);
        j.die(4, "the kernelcache could not be decoded");
    }
    let got = sha256_file(&cache).unwrap_or_default();
    if got != j.a.kc_sha {
        j.die(3, &format!("the decoded kernelcache is {}, the pins say {}", got, j.a.kc_sha));
    }
    let profile = j.kit(&j.a.profile);
    let want = j.run_stdout(&["prelink".into(), "pin".into(), s(&profile)]).map(|t| t.trim_end_matches('\n').to_string());
    match want {
        Some(w) if w == got => {}
        Some(w) => j.die(3, &format!("the profile pins kernelcache {}, the setup's pin is {}", w, j.a.kc_sha)),
        None => j.die(3, "the profile's kernelcache pin cannot be read"),
    }
    j.timing("kernelcache");

    // ---- 2. the steps of kernel/prelink/build.sh, without the reference and the record
    j.stage = "native-input".into();
    j.progress(10, "Preparing the hosted kernel");
    if fs::copy(j.kit("kernel/xnu.macho"), kw.join("xnu.macho")).is_err() {
        j.die(2, "xnu.macho cannot be copied into the work folder");
    }
    j.step("native-input", &[w("xnu.macho"), w("native.macho"), w("native-input.json")]);
    j.stage = "merge-reviewed".into();
    let mut extra: Vec<String> = Vec::new();
    for d in j.a.reviewed_dirs.clone() {
        let dir = j.kit(&format!("{}/{}", pre, d));
        let mut names: Vec<String> = fs::read_dir(&dir)
            .map(|rd| rd.flatten().filter_map(|e| e.file_name().into_string().ok()).collect())
            .unwrap_or_default();
        // the shell's glob reviewed-*-BUILD-*.json, in its sorted order
        names.retain(|n| n.starts_with("reviewed-") && n.ends_with(".json") && n.contains(&format!("-{}-", build)));
        names.sort();
        for n in names {
            let p = dir.join(&n);
            if p.is_file() {
                extra.push(s(&p));
            }
        }
    }
    let mut args = vec![
        "--reviewed".to_string(),
        s(&j.kit(&format!("{}/{}", pre, j.a.reviewed))),
        "--native".into(),
        w("native.macho"),
        "--out".into(),
        w("reviewed.merged.json"),
    ];
    args.extend(extra);
    j.step("merge-reviewed", &args);
    let reviewed = w("reviewed.merged.json");
    j.stage = "roots".into();
    j.progress(14, "Choosing Apple's kexts");
    j.step("roots", &[s(&cache), w("select.json"), s(&profile)]);
    j.stage = "hosted".into();
    j.step("hosted", &[s(&cache), w("kernelcache.hosted.macho"), w("hosted.json"), "--closure".into(), w("select.json")]);
    let input = if kw.join("kernelcache.hosted.macho").is_file() { w("kernelcache.hosted.macho") } else { s(&cache) };
    j.timing("prepare");

    let xpd = s(&j.kit(xp));
    let native = w("native.macho");
    j.stage = "match".into();
    j.progress(20, "Pairing Apple's kernel with the hosted one");
    j.step("match", &[input.clone(), native.clone(), "--out".into(), w("match.map.json"), "--xnuprelink".into(), xpd.clone()]);
    j.timing("match");
    j.stage = "align".into();
    j.progress(40, "Pairing what is left");
    let common = |extra: &[&str]| -> Vec<String> {
        let mut v: Vec<String> = vec![
            "--xnuprelink".into(),
            xpd.clone(),
            "--kernelcache".into(),
            input.clone(),
            "--native".into(),
            native.clone(),
            "--map".into(),
            w("match.map.json"),
        ];
        v.extend(extra.iter().map(|x| x.to_string()));
        v
    };
    j.step(
        "align",
        &common(&["--reference", &native, "--also", &reviewed, "--out", &w("aligned-native.json")]),
    );
    j.stage = "kclasses".into();
    j.step("kclasses", &common(&["--reviewed", &reviewed, "--out", &w("kclasses.json")]));
    j.stage = "structors".into();
    j.step(
        "structors",
        &common(&["--reviewed", &reviewed, "--classes", &w("kclasses.json"), "--out", &w("structors.json")]),
    );
    j.stage = "vtables".into();
    j.step(
        "vtables",
        &common(&[
            "--reviewed",
            &reviewed,
            "--classes",
            &w("kclasses.json"),
            "--also",
            &w("structors.json"),
            "--weak",
            &w("aligned-native.json"),
            "--out",
            &w("vtables.json"),
        ]),
    );
    j.timing("align");

    j.stage = "emit".into();
    j.progress(60, "Writing the kernel collection");
    let pairs = s(&j.kit(&format!("{}/pairs-{}.json", pre, build)));
    let stubs = s(&j.kit(&format!("{}/stubs-{}.json", pre, build)));
    j.step(
        "emit",
        &[
            "--xnuprelink".to_string(),
            xpd.clone(),
            "--kernelcache".into(),
            input.clone(),
            "--original-kernelcache".into(),
            s(&cache),
            "--native".into(),
            native.clone(),
            "--map".into(),
            w("match.map.json"),
            "--roots".into(),
            w("select.json"),
            "--reviewed".into(),
            reviewed.clone(),
            "--aligned".into(),
            w("kclasses.json"),
            "--aligned".into(),
            w("vtables.json"),
            "--aligned".into(),
            w("structors.json"),
            "--aligned".into(),
            w("aligned-native.json"),
            "--pairs".into(),
            pairs.clone(),
            "--stubs".into(),
            stubs.clone(),
            "--output".into(),
            w("kernel.kc"),
            "--report".into(),
            w("kernel.kc.prelink.json"),
        ],
    );
    j.timing("emit");

    j.stage = "audit".into();
    j.progress(85, "Checking every kext import");
    j.step(
        "audit",
        &[
            "--xnuprelink".to_string(),
            xpd.clone(),
            "--kernelcache".into(),
            s(&cache),
            "--collection".into(),
            w("kernel.kc"),
            "--pairs".into(),
            pairs,
            "--stubs".into(),
            stubs,
            "--reviewed".into(),
            reviewed.clone(),
            "--report".into(),
            w("kernel.kc.binds.json"),
        ],
    );
    if let Ok(t) = fs::read(&j.log) {
        for l in String::from_utf8_lossy(&t).lines() {
            if ["audit", "unresolved", "record", "wrote"].iter().any(|p| l.starts_with(p)) {
                out(&format!("ASOFT: {} {}", tag, l));
            }
        }
    }
    j.timing("audit");

    // ---- 3. the chunk hash list the image set carries, and what the runner checks after the unpack
    j.stage = "hashes".into();
    j.progress(92, "Hashing the collection");
    let null = kw.join("hashes.out");
    if !matches!(j.run_logged(&["image".into(), "hashes".into(), w("kernel.kc"), w("kernel.kc.hashes")], &null), Ok(0)) {
        j.die(4, "the chunk hash list failed");
    }
    let _ = fs::remove_file(&null);
    let nonempty = |n: &str| fs::metadata(kw.join(n)).map(|m| m.len() > 0).unwrap_or(false);
    if !nonempty("kernel.kc") || !nonempty("kernel.kc.hashes") {
        j.die(6, "an output is empty");
    }
    let mut magic = [0u8; 4];
    if File::open(kw.join("kernel.kc")).and_then(|mut f| f.read_exact(&mut magic)).is_err() || magic != [0xcf, 0xfa, 0xed, 0xfe] {
        j.die(6, "kernel.kc is not a 64-bit Mach-O");
    }
    // a one-line summary of the audit report (1.7 MB, not needed after this): the members of its counts object, no newline.
    // A report with no counts is a failure, not a 1.7 MB "summary".
    let counts = fs::read(kw.join("kernel.kc.binds.json")).ok().and_then(|r| audit_counts(&r));
    let counts = match counts {
        Some(c) if !c.is_empty() && c.len() <= 200 => c,
        _ => j.die(6, "the audit report has no counts"),
    };
    if fs::write(kw.join("kernel.kc.binds.summary"), counts.as_bytes()).is_err() {
        j.die(6, "the audit summary cannot be written");
    }
    j.stage = "sums".into();
    let mut sumtxt = String::new();
    for n in ["kernel.kc", "kernel.kc.hashes", "kernel.kc.binds.summary"] {
        match sha256_file(&kw.join(n)) {
            Ok(h) => sumtxt.push_str(&format!("{}  {}\n", h, n)),
            Err(_) => j.die(6, "sums.txt"),
        }
    }
    if fs::write(kw.join("sums.txt"), sumtxt.as_bytes()).is_err() {
        j.die(6, "sums.txt");
    }
    print!("{}", sumtxt);
    let _ = std::io::stdout().flush();
    j.timing("hashes");

    j.stage = "done".into();
    j.progress(100, "Done");
    let size = fs::metadata(kw.join("kernel.kc")).map(|m| m.len()).unwrap_or(0);
    out(&format!("ASOFT: {} ok: kernel.kc {} bytes, {}, audit {}", tag, size, &sumtxt[..16], counts));
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn build_numbers() {
        assert!(is_build("24A446"));
        assert!(is_build("26B131"));
        assert!(is_build("20H392"));
        assert!(is_build("24S118"));
        assert!(is_build("23F84a"));
        assert!(!is_build("24a446"));
        assert!(!is_build("A446"));
        assert!(!is_build("24A"));
        assert!(!is_build("24A446ab"));
        assert!(!is_build(""));
    }

    #[test]
    fn counts_as_the_script_cut_them() {
        let r = b"{\n \"x\": 1,\n \"counts\": {\"unpaired\": 9, \"paired\": 2711,\n \"stub\": 93, \"absent\": 1},\n \"y\": {}}";
        assert_eq!(audit_counts(r).unwrap(), "\"unpaired\":9,\"paired\":2711,\"stub\":93,\"absent\":1");
        assert!(audit_counts(b"{\"a\":1}").is_none());
    }

    #[test]
    fn sums_are_checked_and_paths_confined() {
        let d = std::env::temp_dir().join(format!("asoft-setup-test-{}", std::process::id()));
        fs::create_dir_all(d.join("a")).unwrap();
        fs::write(d.join("a/f"), b"abc").unwrap();
        let abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        assert_eq!(check_sums(&d, &format!("{}  a/f\n", abc)).unwrap(), 1);
        assert!(check_sums(&d, &format!("{}  a/g\n", abc)).is_err());
        assert!(check_sums(&d, &format!("{}  a/f\n", "0".repeat(64))).is_err());
        assert!(check_sums(&d, &format!("{}  ../x\n", abc)).is_err());
        assert!(check_sums(&d, "not a line\n").is_err());
        fs::remove_dir_all(&d).unwrap();
    }

    #[test]
    fn hex_shapes() {
        assert!(is_hex64(&"a".repeat(64)));
        assert!(!is_hex64(&"A".repeat(64)));
        assert!(!is_hex64("abc"));
    }
}
