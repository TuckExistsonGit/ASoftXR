//! `ios7-image`: iOS 7.1.2's decrypted HFS+ root volume into the image set the hosted engine boots, with no mount and no other
//! system. It is D:\ios7's Python steps in one pass: hfs2seed.py (the walk; decmpfs; hard links as copies; /private/var apart;
//! the slot files), resign7.py (patches, thin arm64, SHA-256 signatures; ios7_sign.rs), mktrust7.py and mkset7.sh (the trust
//! cache and the manifest). Where those wrote a tar that a booted system unpacked into an APFS volume, the volume is written
//! here (ios7_apfs.rs).
//!
//!   SET/os.img                  an APFS container with the root tree (everything but what is below /private/var)
//!   SET/os.img.hashes           its chunk hash list
//!   SET/data.seed               the /private/var tar
//!   SET/trust/static.trustcache the CDHashes of the signed code
//!   SET/overlay/userland/xnuhost.conf, SET/manifest.json
//!   SET/os.img.undo             what `ios7-update` needs to go back to Apple's files (ios7_undo.rs)
//!
//! `ios7-update` makes the same set again with another kit from a finished one, os.img and os.img.undo in the place of the root
//! volume: the bytes are those `ios7-image` makes of the volume with that kit. data.seed stays the set's (the user's data was started
//! from it), and so nothing of it is written.

use crate::ios7_apfs::{self as apfs, Image, Node, VolumeSpec, S_IFDIR, S_IFLNK, S_IFMT, S_IFREG};
use crate::ios7_hfs::{self as hfs, Entry, Volume, ROOT_ID};
use crate::ios7_sign::{self as sign, Content, Old, Part, Run, Src};
use crate::ios7_undo::{self as undo, Item, Undo};
use crate::plist::{self, P};
use base64::Engine;
use oneios_common::pyjson::{self, Value};
use oneios_common::pytar;
use rayon::prelude::*;
use sha2::{Digest, Sha256};
use std::collections::{BTreeMap, HashMap};
use std::fs::{self, File};
use std::io::{BufWriter, Read, Write};
use std::path::{Path, PathBuf};
use std::sync::Arc;

/// The rules that make the trimmed root (files iOS 7 boots without).
const TRIM_RULES: &str = include_str!("ios7-trim.rules");
const FSTAB: &[u8] = b"# iOS 7 on the hosted kernel: / and /private/var are mounted by the kernel\n";
const XNUHOST_CONF: &[u8] = b"# iOS 7 (iPhone 5s is @2x)\nscale=2\n";
const VOLUME_NAME: &str = "iOS7";
/// Every entry's time in the set (hfs2seed.py's).
const MTIME: u64 = 1_404_000_000;
const SLOT_MIB: [u64; 10] = [48, 48, 8, 8, 8, 8, 1, 1, 1, 1];
const CACHE_DIR: &str = "System/Library/Caches/com.apple.dyld/";
const GL_BUNDLE: &str = "System/Library/Frameworks/OpenGLES.framework/GLEngine.bundle";

#[derive(clap::Args, Debug)]
pub struct Args {
    /// The decrypted root volume, a raw HFS+ image (ios7-root makes it)
    #[arg(long)]
    pub root: PathBuf,
    /// patches-11D257.json: the byte runs to change before files are signed again
    #[arg(long)]
    pub patches: PathBuf,
    /// The folder with the slot files (slot0 .. slot9, those that are there)
    #[arg(long)]
    pub slots: PathBuf,
    /// The set's folder
    #[arg(long)]
    pub out: PathBuf,
    /// The UUID of os.img's volume
    #[arg(long)]
    pub volume_uuid: String,
    /// The manifest's "id"
    #[arg(long)]
    pub set_id: String,
    /// The SHA-256 of the kit the patches and slots are of, for the manifest
    #[arg(long)]
    pub kit_sha256: Option<String>,
    /// Trim rules ("drop RULE" / "keep RULE" lines) in place of the built-in ones
    #[arg(long)]
    pub rules: Option<PathBuf>,
    /// Also write "CDHASH HASHTYPE PATH" lines here
    #[arg(long)]
    pub cdhashes: Option<PathBuf>,
}

#[derive(clap::Args, Debug)]
pub struct UpdateArgs {
    /// The finished set's folder; it is only read
    #[arg(long)]
    pub set: PathBuf,
    #[arg(long)]
    pub patches: PathBuf,
    #[arg(long)]
    pub slots: PathBuf,
    /// The folder of the new files, another one than the set's
    #[arg(long)]
    pub out: PathBuf,
    #[arg(long)]
    pub volume_uuid: String,
    #[arg(long)]
    pub set_id: String,
    #[arg(long)]
    pub kit_sha256: Option<String>,
    #[arg(long)]
    pub rules: Option<PathBuf>,
}

pub fn progress(pct: u64, text: &str) {
    let mut o = std::io::stdout();
    let _ = writeln!(o, "ASOFT: progress {pct} {text}");
    let _ = o.flush();
}

fn say(line: &str) {
    let mut o = std::io::stdout();
    let _ = writeln!(o, "ASOFT: {line}");
    let _ = o.flush();
}

pub fn main(a: Args) -> i32 {
    match run(&a) {
        Ok(()) => 0,
        Err(e) => {
            eprintln!("ios7-image: {e}");
            1
        }
    }
}

pub fn main_update(a: UpdateArgs) -> i32 {
    match update(&a) {
        Ok(()) => 0,
        Err(e) => {
            eprintln!("ios7-update: {e}");
            1
        }
    }
}

// ------------------------------------------------------------------------------------------------------ inputs

pub struct Rules {
    drops: Vec<String>,
    keeps: Vec<String>,
}

/// fnmatch's `*`, `?` and `[...]`; `*` also matches `/`.
fn glob(p: &[u8], s: &[u8]) -> bool {
    let (mut pi, mut si, mut star) = (0, 0, None::<(usize, usize)>);
    while si < s.len() {
        let step = match p.get(pi) {
            Some(b'*') => {
                star = Some((pi, si));
                pi += 1;
                continue;
            }
            Some(b'?') => Some(1),
            Some(b'[') => match p[pi + 1..].iter().skip(1).position(|c| *c == b']') {
                Some(end) => {
                    let mut set = &p[pi + 1..pi + 2 + end];
                    let not = set.first() == Some(&b'!');
                    if not {
                        set = &set[1..];
                    }
                    let mut hit = false;
                    let mut i = 0;
                    while i < set.len() {
                        if i + 2 < set.len() && set[i + 1] == b'-' {
                            hit |= (set[i]..=set[i + 2]).contains(&s[si]);
                            i += 3;
                        } else {
                            hit |= set[i] == s[si];
                            i += 1;
                        }
                    }
                    (hit != not).then_some(end + 3)
                }
                None => (s[si] == b'[').then_some(1),
            },
            Some(c) => (*c == s[si]).then_some(1),
            None => None,
        };
        match (step, star) {
            (Some(n), _) => {
                pi += n;
                si += 1;
            }
            (None, Some((sp, ss))) => {
                pi = sp + 1;
                si = ss + 1;
                star = Some((sp, ss + 1));
            }
            (None, None) => return false,
        }
    }
    p[pi.min(p.len())..].iter().all(|c| *c == b'*')
}

impl Rules {
    pub fn parse(text: &str) -> Result<Rules, String> {
        let mut r = Rules { drops: Vec::new(), keeps: Vec::new() };
        for line in text.lines() {
            let line = line.split('#').next().unwrap_or("").trim();
            if line.is_empty() {
                continue;
            }
            match line.split_once(char::is_whitespace) {
                Some(("drop", rule)) => r.drops.push(rule.trim().into()),
                Some(("keep", rule)) => r.keeps.push(rule.trim().into()),
                _ => return Err(format!("a rules line that is neither drop nor keep: {line}")),
            }
        }
        Ok(r)
    }

    fn matches(rule: &str, path: &str) -> bool {
        if rule.contains(['*', '?', '[']) {
            glob(rule.as_bytes(), path.as_bytes()) || glob(format!("{rule}/*").as_bytes(), path.as_bytes())
        } else {
            let r = rule.trim_end_matches('/');
            path == r || path.strip_prefix(r).is_some_and(|rest| rest.starts_with('/'))
        }
    }

    /// `path` starts with "/".
    pub fn drops(&self, path: &str) -> bool {
        !self.keeps.iter().any(|k| Self::matches(k, path)) && self.drops.iter().any(|d| Self::matches(d, path))
    }
}

fn unhex(s: &str) -> Result<Vec<u8>, String> {
    if s.len() % 2 != 0 || !s.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err(format!("not hex: {s}"));
    }
    Ok((0..s.len()).step_by(2).map(|i| u8::from_str_radix(&s[i..i + 2], 16).unwrap()).collect())
}

/// A run is [offset, old, new, why]. old: the bytes as hex, or {"len": N, "sha256": HEX}. new: the bytes as hex, or a list of
/// hex strings and [from, length] pieces of the run's own original.
pub fn parse_patches(text: &str) -> Result<BTreeMap<String, Vec<Run>>, String> {
    let doc = pyjson::parse(text).map_err(|e| format!("the patches: {e}"))?;
    let files = doc.get("files").and_then(Value::as_dict).ok_or("the patches have no \"files\"")?;
    let mut out = BTreeMap::new();
    for (path, f) in files {
        let bad = || format!("the patches of {path}: not [offset, old, new, why]");
        let mut runs = Vec::new();
        for r in f.get("runs").and_then(Value::as_list).ok_or_else(bad)? {
            let r = r.as_list().filter(|r| r.len() == 4).ok_or_else(bad)?;
            let old = match r[1].as_str() {
                Some(s) => Old::Bytes(unhex(s)?),
                None => Old::Sha256 {
                    len: r[1].get("len").and_then(Value::as_u64).ok_or_else(bad)?,
                    hash: unhex(r[1].get("sha256").and_then(Value::as_str).ok_or_else(bad)?)?.try_into().map_err(|_| bad())?,
                },
            };
            let new = match r[2].as_str() {
                Some(s) => vec![Part::Bytes(unhex(s)?)],
                None => r[2]
                    .as_list()
                    .ok_or_else(bad)?
                    .iter()
                    .map(|p| match p.as_str() {
                        Some(s) => unhex(s).map(Part::Bytes),
                        None => {
                            let k = p.as_list().filter(|k| k.len() == 2).ok_or_else(bad)?;
                            Ok(Part::Keep(k[0].as_u64().ok_or_else(bad)?, k[1].as_u64().ok_or_else(bad)?))
                        }
                    })
                    .collect::<Result<Vec<_>, String>>()?,
            };
            runs.push(Run { at: r[0].as_u64().ok_or_else(bad)?, old, new, why: r[3].as_str().ok_or_else(bad)?.to_string() });
        }
        out.insert(path.clone(), runs);
    }
    Ok(out)
}

/// "entitlements" of the table: {path: XML of the keys a program gets on top of its own}
pub fn parse_entitlements(text: &str) -> Result<BTreeMap<String, String>, String> {
    let doc = pyjson::parse(text).map_err(|e| format!("the patches: {e}"))?;
    let Some(v) = doc.get("entitlements") else { return Ok(BTreeMap::new()) };
    let bad = || "the patches' \"entitlements\" are not {path: text}".to_string();
    let mut out = BTreeMap::new();
    for (path, x) in v.as_dict().ok_or_else(bad)? {
        out.insert(path.clone(), x.as_str().ok_or_else(bad)?.to_string());
    }
    Ok(out)
}

/// "without" of the table: {path: [the keys of its own entitlements a program is signed without]}; the path "*": every program that has them
pub fn parse_without(text: &str) -> Result<BTreeMap<String, Vec<String>>, String> {
    let doc = pyjson::parse(text).map_err(|e| format!("the patches: {e}"))?;
    let Some(v) = doc.get("without") else { return Ok(BTreeMap::new()) };
    let bad = || "the patches' \"without\" is not {path: [key]}".to_string();
    let mut out = BTreeMap::new();
    for (path, x) in v.as_dict().ok_or_else(bad)? {
        let keys = x.as_list().ok_or_else(bad)?.iter().map(|k| k.as_str().map(str::to_string)).collect::<Option<Vec<_>>>().ok_or_else(bad)?;
        out.insert(path.clone(), keys);
    }
    Ok(out)
}

pub fn parse_uuid(s: &str) -> Result<[u8; 16], String> {
    let groups: Vec<&str> = s.split('-').collect();
    if groups.iter().map(|g| g.len()).collect::<Vec<_>>() != [8, 4, 4, 4, 12] {
        return Err(format!("not a UUID: {s}"));
    }
    Ok(unhex(&groups.concat())?.try_into().unwrap())
}

// ------------------------------------------------------------------------------------------------------ outputs

/// What a first start leaves in the user's preferences, so that iOS 7 goes to its home screen as the other guests do (hk_guests.rs): DataMigration compares
/// LastSystemVersion with the system's build and does nothing when they agree; accountsd has a record of its own and asks for a migration without it; SpringBoard opens the Setup app when
/// PSSetupAssistantNeedsToRun says so: ForceNoBuddy answers no; without it the flags, a SetupVersion above 4 and a device management answer would all be needed.
pub fn first_start_done() -> Vec<(String, Vec<u8>)> {
    let pref = |domain: &str, values: Vec<(&str, P)>| (format!("mobile/Library/Preferences/{domain}.plist"), plist::dumps_binary(&P::dict(values)));
    vec![
        pref("com.apple.migration", vec![("LastSystemVersion", P::Str("11D257".into()))]),
        pref("com.apple.accountsd", vec![("LastMigrationSystemVersion", P::Str("11D257".into()))]),
        pref("com.apple.purplebuddy", vec![("ForceNoBuddy", P::Bool(true)), ("SetupDone", P::Bool(true)), ("SetupFinishedAllSteps", P::Bool(true)), ("SetupVersion", P::Int(11))]),
    ]
}

/// data.seed as Python's tarfile writes it.
struct Tar {
    w: BufWriter<File>,
    at: u64,
    entries: u64,
}

impl Tar {
    fn create(path: &Path) -> Result<Tar, String> {
        let f = File::create(path).map_err(|e| format!("{}: {e}", path.display()))?;
        Ok(Tar { w: BufWriter::with_capacity(1 << 20, f), at: 0, entries: 0 })
    }

    fn put(&mut self, data: &[u8]) -> Result<(), String> {
        self.at += data.len() as u64;
        self.w.write_all(data).map_err(|e| format!("writing data.seed: {e}"))
    }

    #[allow(clippy::too_many_arguments)]
    fn header(&mut self, name: &str, kind: u8, mode: u16, uid: u32, gid: u32, size: u64, target: &str, xattrs: &[(String, Vec<u8>)]) -> Result<(), String> {
        let mut info = pytar::TarInfo::new(name);
        info.kind = kind;
        info.mode = mode.into();
        info.uid = uid.into();
        info.gid = gid.into();
        info.size = size.into();
        info.mtime = MTIME.into();
        info.linkname = target;
        info.pax = xattrs.iter().map(|(k, v)| (format!("LIBARCHIVE.xattr.{k}"), base64::engine::general_purpose::STANDARD.encode(v))).collect();
        let mut h = Vec::with_capacity(1024);
        info.write_header(&mut h);
        self.entries += 1;
        self.put(&h)
    }

    fn pad(&mut self) -> Result<(), String> {
        let n = self.at.next_multiple_of(pytar::BLOCK as u64) - self.at;
        self.put(&vec![0; n as usize])
    }

    fn close(mut self) -> Result<u64, String> {
        let n = pytar::end(self.at) - self.at;
        self.put(&vec![0; n as usize])?;
        self.w.flush().map_err(|e| format!("writing data.seed: {e}"))?;
        Ok(self.entries)
    }
}

fn der(tag: u8, body: &[u8]) -> Vec<u8> {
    let mut v = vec![tag];
    if body.len() < 0x80 {
        v.push(body.len() as u8);
    } else {
        let b = body.len().to_be_bytes();
        let skip = b.iter().take_while(|x| **x == 0).count();
        v.push(0x80 | (b.len() - skip) as u8);
        v.extend_from_slice(&b[skip..]);
    }
    v.extend_from_slice(body);
    v
}

/// mktrust7.py: an IM4P "trst" around a version 2 trust cache module.
pub fn trust_cache(hashes: &[([u8; 20], u8)]) -> Vec<u8> {
    let entries: BTreeMap<[u8; 20], u8> = hashes.iter().cloned().collect();
    let mut body = Vec::with_capacity(24 * entries.len());
    for (h, t) in &entries {
        body.extend(h);
        body.extend([*t, 0, 0, 0]);
    }
    let mut module = 2u32.to_le_bytes().to_vec();
    module.extend(&Sha256::digest(&body)[..16]);
    module.extend((entries.len() as u32).to_le_bytes());
    module.extend(&body);
    let mut inner = der(0x16, b"IM4P");
    inner.extend(der(0x16, b"trst"));
    inner.extend(der(0x16, b"asoft ios7 11D257"));
    inner.extend(der(0x04, &module));
    der(0x30, &inner)
}

struct Hashed {
    size: u64,
    sha256: String,
    whole: [u8; 32],
    /// of each 1 MiB
    chunks: Vec<u8>,
}

fn hash_file(path: &Path) -> Result<Hashed, String> {
    const CHUNK: usize = 1 << 20;
    let err = |e: std::io::Error| format!("{}: {e}", path.display());
    let mut f = File::open(path).map_err(err)?;
    let mut buf = vec![0u8; 8 * CHUNK];
    let (mut size, mut whole, mut chunks) = (0u64, Sha256::new(), Vec::new());
    loop {
        let mut n = 0;
        while n < buf.len() {
            let got = f.read(&mut buf[n..]).map_err(err)?;
            if got == 0 {
                break;
            }
            n += got;
        }
        if n == 0 {
            break;
        }
        let data = &buf[..n];
        let ((), parts) = rayon::join(|| whole.update(data), || data.par_chunks(CHUNK).map(|c| <[u8; 32]>::from(Sha256::digest(c))).collect::<Vec<_>>());
        chunks.extend(parts.concat());
        size += n as u64;
    }
    let whole = <[u8; 32]>::from(whole.finalize());
    let sha256 = whole.iter().map(|b| format!("{b:02x}")).collect();
    Ok(Hashed { size, sha256, whole, chunks })
}

/// The chunk hash list of docs/image-format.md section 4.
fn hash_list(h: &Hashed) -> Vec<u8> {
    let mut v = b"OIHL1\0\0\0".to_vec();
    v.extend((1u32 << 20).to_le_bytes());
    v.extend(1u32.to_le_bytes());
    v.extend(h.size.to_le_bytes());
    v.extend((h.chunks.len() as u64 / 32).to_le_bytes());
    v.extend(&h.chunks);
    v
}

fn write(path: &Path, data: &[u8]) -> Result<(), String> {
    fs::write(path, data).map_err(|e| format!("{}: {e}", path.display()))
}

// ------------------------------------------------------------------------------------------------------ the walk

const NO_SEED: &str = "a file of the data seed in an update";

struct Job {
    patches: BTreeMap<String, Vec<Run>>,
    entitlements: BTreeMap<String, String>,
    without: BTreeMap<String, Vec<String>>,
    patched: usize,
    rules: Rules,
    img: Image,
    /// data.seed; None in an update, which leaves the set's
    tar: Option<Tar>,
    nodes: Vec<Node>,
    /// folders of the volume by path ("" is the root)
    folders: HashMap<String, u64>,
    next_id: u64,
    cdhashes: Vec<([u8; 20], u8)>,
    cd_text: String,
    dropped: Vec<String>,
    trimmed: Vec<String>,
    seed_code: Vec<([u8; 20], String)>,
    items: Vec<Item>,
    bytes: u64,
    expect: u64,
    shown: u64,
}

/// The volume and, by number, the files that have hard links.
struct Root<'a> {
    vol: &'a Volume,
    inodes: HashMap<u32, &'a Entry>,
}

impl Job {
    fn tick(&mut self, n: u64) {
        self.bytes += n;
        let pct = 3 + (self.bytes.min(self.expect) * 77) / self.expect.max(1);
        if pct >= self.shown + 2 {
            self.shown = pct;
            progress(pct, &format!("Writing the system volume ({} MB)", self.bytes >> 20));
        }
    }

    fn hashed(&mut self, hash: [u8; 20], path: &str) {
        self.cdhashes.push((hash, 2));
        let hex: String = hash.iter().map(|b| format!("{b:02x}")).collect();
        self.cd_text.push_str(&format!("{hex} 2 /{path}\n"));
    }

    fn add_node(&mut self, path: &str, mode: u16, uid: u32, gid: u32, xattrs: Vec<(String, Vec<u8>)>, target: Option<String>) -> Result<u64, String> {
        let (dir, name) = path.rsplit_once('/').unwrap_or(("", path));
        let parent = self.folder(dir)?;
        let id = self.next_id;
        self.next_id += 1;
        if mode & S_IFMT == S_IFDIR {
            self.folders.insert(path.to_string(), id);
        }
        self.nodes.push(Node { id, parent, name: name.to_string(), mode, uid, gid, size: 0, start: 0, xattrs, target });
        Ok(id)
    }

    /// The folder at `path`, made (0755, root) with those above it when the volume has none.
    fn folder(&mut self, path: &str) -> Result<u64, String> {
        match self.folders.get(path) {
            Some(id) => Ok(*id),
            None => self.add_node(path, S_IFDIR | 0o755, 0, 0, Vec::new(), None),
        }
    }

    /// A file into the volume: the CDHash of a signed one.
    #[allow(clippy::too_many_arguments)]
    fn file(&mut self, path: &str, mode: u16, uid: u32, gid: u32, xattrs: Vec<(String, Vec<u8>)>, mut c: Content, plan: Option<sign::Plan>) -> Result<Option<[u8; 20]>, String> {
        self.add_node(path, S_IFREG | mode, uid, gid, xattrs, None)?;
        let mut e = self.img.begin();
        let img = &mut self.img;
        let hash = sign::emit(&mut c, plan.as_ref(), |piece| img.append(&mut e, piece))?;
        let n = self.nodes.last_mut().ok_or("no node")?;
        n.size = e.len;
        n.start = if e.len > 0 { e.start } else { 0 };
        if e.len != c.len() {
            return Err(format!("{path}: {} bytes written of {}", e.len, c.len()));
        }
        self.tick(e.len);
        Ok(hash)
    }

    fn walk(&mut self, from: &Root, parent: u32, path: &str, depth: u32) -> Result<(), String> {
        if depth > 64 {
            return Err(format!("{path}: folders nested deeper than 64"));
        }
        let vol = from.vol;
        let mut kids: Vec<&Entry> = vol.children.get(&parent).map(|v| v.iter().collect()).unwrap_or_default();
        kids.sort_by(|a, b| a.name.cmp(&b.name));
        for e in kids {
            let name = e.name.as_str();
            if parent == ROOT_ID && (name.starts_with('\0') || name.starts_with(".HFS+ Private Directory Data")) {
                self.dropped.push(format!("{name:?}"));
                continue;
            }
            if name.contains('/') || name.contains('\0') || name == "." || name == ".." || name.is_empty() {
                self.dropped.push(format!("{path}/{name:?}"));
                continue;
            }
            let p = if path.is_empty() { name.to_string() } else { format!("{path}/{name}") };
            let (mut owner, mut group, mut mode, special) = e.bsd();
            let mut rec: &Entry = e;
            let mut xa_id = e.id;
            let mut hard = false;
            if !e.folder {
                if &e.rec[48..56] == b"hlnkhfs+" {
                    rec = from.inodes.get(&special).copied().ok_or_else(|| format!("/{p}: a hard link to nothing"))?;
                    (owner, group, mode, _) = rec.bsd();
                    xa_id = rec.id;
                    hard = true;
                } else if self.rules.drops(&format!("/{p}")) {
                    self.trimmed.push(p);
                    continue;
                }
            }
            let mut xa: Vec<(String, Vec<u8>)> = vol.xattrs.get(&xa_id).cloned().unwrap_or_default();
            let decmpfs = xa.iter().position(|x| x.0 == "com.apple.decmpfs").map(|i| xa.remove(i).1);
            let perm = if mode != 0 { mode & 0o7777 } else if e.folder { 0o755 } else { 0o644 };
            let var = p.strip_prefix("private/var/");
            if e.folder {
                match var {
                    Some(rel) => self.tar.as_mut().ok_or(NO_SEED)?.header(rel, pytar::DIR, perm, owner, group, 0, "", &xa)?,
                    None => {
                        self.items.push(Item { path: p.clone(), mode: S_IFDIR | perm, uid: owner, gid: group, xattrs: xa.clone(), ..Item::default() });
                        self.add_node(&p, S_IFDIR | perm, owner, group, xa, None)?;
                    }
                }
                self.walk(from, e.id, &p, depth + 1)?;
                continue;
            }
            let fork = |at: usize, kind: u8| vol.fork(&rec.rec[at..at + 80], rec.id, kind).map_err(|x| format!("/{p}: {x}"));
            match mode & S_IFMT {
                S_IFLNK => {
                    let target = String::from_utf8(fork(88, 0)?.all()?).map_err(|_| format!("/{p}: a link target that is not UTF-8"))?;
                    match var {
                        Some(rel) => self.tar.as_mut().ok_or(NO_SEED)?.header(rel, pytar::SYM, perm, owner, group, 0, &target, &xa)?,
                        None => {
                            self.items.push(Item { path: p.clone(), mode: S_IFLNK | perm, uid: owner, gid: group, xattrs: xa.clone(), target: target.clone(), ..Item::default() });
                            self.add_node(&p, S_IFLNK | perm, owner, group, xa, Some(target))?;
                        }
                    }
                }
                S_IFREG | 0 => {
                    let src = match &decmpfs {
                        Some(d) => Src::Mem(hfs::decmpfs(d, || fork(168, 0xff)?.all()).map_err(|x| format!("/{p}: {x}"))?),
                        None => Src::Fork(fork(88, 0)?),
                    };
                    self.regular(&p, perm, owner, group, xa, src, hard)?;
                }
                _ => self.dropped.push(format!("{p} (mode {mode:o})")),
            }
        }
        Ok(())
    }

    /// A file of the volume with its original content (`hard`: a hard link, which the trim rules leave alone): patched, signed again and written, or into the seed.
    #[allow(clippy::too_many_arguments)]
    fn regular(&mut self, p: &str, perm: u16, owner: u32, group: u32, xa: Vec<(String, Vec<u8>)>, src: Src, hard: bool) -> Result<(), String> {
        let src = if p == "private/etc/fstab" { Src::Mem(FSTAB.to_vec()) } else { src };
        let mut c = Content::plain(src);
        let cache = p.starts_with(CACHE_DIR);
        if let Some(runs) = self.patches.get(p) {
            if !cache {
                sign::thin(&mut c).map_err(|x| format!("/{p}: {x}"))?;
            }
            sign::apply_patches(&mut c, runs).map_err(|x| format!("/{p}: {x}"))?;
            self.patched += 1;
        }
        if let Some(x) = self.entitlements.get(p) {
            c.entitlements = x.clone();
        }
        if let Some(x) = self.without.get(p) {
            c.without = x.clone();
        }
        if let Some(x) = self.without.get("*") {
            c.without_any = x.clone();
        }
        let plan = if cache { sign::plan_cache(&mut c) } else { sign::plan_macho(&mut c) }.map_err(|x| format!("/{p}: {x}"))?;
        let hash = match p.strip_prefix("private/var/") {
            Some(rel) => {
                let size = plan.as_ref().map_or(c.len(), sign::Plan::len);
                self.tar.as_mut().ok_or(NO_SEED)?.header(rel, pytar::REG, perm, owner, group, size, "", &xa)?;
                let tar = self.tar.as_mut().ok_or(NO_SEED)?;
                let hash = sign::emit(&mut c, plan.as_ref(), |piece| tar.put(piece))?;
                tar.pad()?;
                self.tick(size);
                hash
            }
            None => {
                let mut item = Item { path: p.to_string(), mode: S_IFREG | perm, uid: owner, gid: group, xattrs: xa.clone(), hard, back: undo::back(&c)?, ..Item::default() };
                let hash = self.file(p, perm, owner, group, xa, c, plan)?;
                let n = self.nodes.last().ok_or("no node")?;
                (item.start, item.size) = (n.start, n.size);
                self.items.push(item);
                hash
            }
        };
        if let Some(h) = hash {
            if p.starts_with("private/var/") {
                self.seed_code.push((h, p.to_string()));
            }
            self.hashed(h, p);
        }
        Ok(())
    }

    /// The entries of a finished set's volume in place of the walk: their originals are read out of its os.img.
    fn again(&mut self, os: &Arc<File>, items: Vec<Item>) -> Result<(), String> {
        for i in items {
            match i.mode & S_IFMT {
                S_IFREG if !i.hard && self.rules.drops(&format!("/{}", i.path)) => self.trimmed.push(i.path),
                S_IFREG => {
                    let src = i.source(os)?;
                    self.regular(&i.path, i.mode & 0o7777, i.uid, i.gid, i.xattrs, src, i.hard)?;
                }
                S_IFLNK if self.rules.drops(&format!("/{}", i.path)) => self.trimmed.push(i.path),
                S_IFLNK | S_IFDIR => {
                    let target = (i.mode & S_IFMT == S_IFLNK).then(|| i.target.clone());
                    self.add_node(&i.path, i.mode, i.uid, i.gid, i.xattrs.clone(), target)?;
                    self.items.push(i);
                }
                _ => return Err(format!("/{}: an entry of no kind", i.path)),
            }
        }
        Ok(())
    }

    /// The slot files (hfs2seed.py --slots): files of known size and unique blocks, to be filled later, and the GL engine's link.
    fn slots(&mut self, dir: &Path) -> Result<(), String> {
        self.folder("usr/lib/asoft7")?;
        self.folder(GL_BUNDLE)?;
        self.add_node(&format!("{GL_BUNDLE}/GLAsoft7"), S_IFLNK | 0o755, 0, 0, Vec::new(), Some("/usr/lib/asoft7/slot0".into()))?;
        for (i, mib) in SLOT_MIB.iter().enumerate() {
            let len = mib << 20;
            let mut c = Content::plain(Src::Slot(i as u32, len));
            let mine = dir.join(format!("slot{i}"));
            let mut hash = None;
            if mine.exists() {
                let data = fs::read(&mine).map_err(|e| format!("{}: {e}", mine.display()))?;
                let mut m = Content::plain(Src::Mem(data));
                let plan = sign::plan_macho(&mut m)?.ok_or_else(|| format!("{}: not a signed arm64 Mach-O", mine.display()))?;
                if plan.len() > len {
                    return Err(format!("{}: larger than its slot of {mib} MiB", mine.display()));
                }
                let mut fresh = Vec::with_capacity(plan.len() as usize);
                hash = sign::emit(&mut m, Some(&plan), |piece| {
                    fresh.extend_from_slice(piece);
                    Ok(())
                })?;
                c.patches.push((0, fresh));
            }
            let path = format!("usr/lib/asoft7/slot{i}");
            self.file(&path, 0o755, 0, 0, Vec::new(), c, None)?;
            if let Some(h) = hash {
                self.hashed(h, &path);
            }
        }
        Ok(())
    }
}

/// What both commands are given: where the set goes, what it is called, the kit.
struct Kit<'a> {
    out: &'a Path,
    /// where data.seed is: the folder of the set
    seed: &'a Path,
    uuid: [u8; 16],
    volume_uuid: &'a str,
    set_id: &'a str,
    sha256: Option<&'a str>,
    slots: &'a Path,
}

fn job(kit: &Kit, patches: &Path, rules: Option<&Path>, seed: bool, expect: u64) -> Result<Job, String> {
    if kit.set_id.is_empty() || !kit.set_id.bytes().all(|b| (b' '..0x7f).contains(&b) && b != b'"' && b != b'\\') {
        return Err("the set id is not a plain line of text".into());
    }
    if kit.sha256.is_some_and(|k| k.len() != 64 || !k.bytes().all(|b| matches!(b, b'0'..=b'9' | b'a'..=b'f'))) {
        return Err("the kit's SHA-256 is not one".into());
    }
    let table = fs::read_to_string(patches).map_err(|e| format!("{}: {e}", patches.display()))?;
    let (patches, entitlements, without) = (parse_patches(&table)?, parse_entitlements(&table)?, parse_without(&table)?);
    let rules = match rules {
        Some(p) => Rules::parse(&fs::read_to_string(p).map_err(|e| format!("{}: {e}", p.display()))?)?,
        None => Rules::parse(TRIM_RULES)?,
    };
    if !kit.slots.is_dir() {
        return Err(format!("{}: not a folder", kit.slots.display()));
    }
    fs::create_dir_all(kit.out.join("trust")).map_err(|e| format!("{}: {e}", kit.out.display()))?;
    fs::create_dir_all(kit.out.join("overlay/userland")).map_err(|e| format!("{}: {e}", kit.out.display()))?;
    // the manifest is what says a set is whole: the old one goes first
    let _ = fs::remove_file(kit.out.join("manifest.json"));
    Ok(Job {
        patches,
        entitlements,
        without,
        patched: 0,
        rules,
        img: Image::create(kit.out.join("os.img").to_str().ok_or("the set's path is not UTF-8")?)?,
        tar: if seed { Some(Tar::create(&kit.out.join("data.seed"))?) } else { None },
        nodes: Vec::new(),
        folders: HashMap::from([(String::new(), apfs::ROOT_INO)]),
        next_id: apfs::FIRST_INO,
        cdhashes: Vec::new(),
        cd_text: String::new(),
        dropped: Vec::new(),
        trimmed: Vec::new(),
        seed_code: Vec::new(),
        items: Vec::new(),
        bytes: 0,
        expect,
        shown: 1,
    })
}

pub fn run(a: &Args) -> Result<(), String> {
    progress(1, "Reading the system volume");
    let kit = Kit {
        out: &a.out,
        seed: &a.out,
        uuid: parse_uuid(&a.volume_uuid)?,
        volume_uuid: &a.volume_uuid,
        set_id: &a.set_id,
        sha256: a.kit_sha256.as_deref(),
        slots: &a.slots,
    };
    let root = a.root.to_str().ok_or("the root image's path is not UTF-8")?;
    let vol = Volume::open(root)?;
    // the private folder of the files that have hard links
    let mut inodes = HashMap::new();
    if let Some(d) = vol.children.get(&ROOT_ID).and_then(|v| v.iter().find(|e| e.name.starts_with("\0\0\0\0HFS+ Private Data"))) {
        for e in vol.children.get(&d.id).into_iter().flatten() {
            if let Some(n) = e.name.strip_prefix("iNode").and_then(|n| n.parse::<u32>().ok()) {
                inodes.insert(n, e);
            }
        }
    }
    // what will be written, for the progress line
    let mut expect: u64 = SLOT_MIB.iter().sum::<u64>() << 20;
    for e in vol.children.values().flatten().filter(|e| !e.folder) {
        expect += match vol.xattrs.get(&e.id).and_then(|x| x.iter().find(|x| x.0 == "com.apple.decmpfs")) {
            Some(d) if d.1.len() >= 16 => u64::from_le_bytes(d.1[8..16].try_into().unwrap()),
            _ => hfs::be64(&e.rec, 88),
        };
    }
    let mut job = job(&kit, &a.patches, a.rules.as_deref(), true, expect)?;
    progress(3, "Writing the system volume");
    job.walk(&Root { vol: &vol, inodes }, ROOT_ID, "", 0)?;
    job.slots(&a.slots)?;
    let mut tar = job.tar.take().ok_or(NO_SEED)?;
    for (name, data) in first_start_done() {
        tar.header(&name, pytar::REG, 0o600, 501, 501, data.len() as u64, "", &[])?;
        tar.put(&data)?;
        tar.pad()?;
    }
    let seed_entries = tar.close()?;
    finish(&kit, job, seed_entries, a.cdhashes.as_deref())
}

/// `ios7-update`: the finished set in `a.set` again with another kit, into `a.out`. The set is only read, and only one whose os.img is
/// the one its undo file is of is taken.
pub fn update(a: &UpdateArgs) -> Result<(), String> {
    progress(1, "Reading the set");
    if a.out == a.set {
        return Err("the new files would go over the set's".into());
    }
    let kit = Kit {
        out: &a.out,
        seed: &a.set,
        uuid: parse_uuid(&a.volume_uuid)?,
        volume_uuid: &a.volume_uuid,
        set_id: &a.set_id,
        sha256: a.kit_sha256.as_deref(),
        slots: &a.slots,
    };
    let was = Undo::read(&a.set.join(undo::NAME))?;
    let path = a.set.join("os.img");
    let have = hash_file(&path)?;
    if have.size != was.os_size || have.whole != was.os_sha256 {
        return Err("os.img is not the one the set's undo file is of".into());
    }
    let os = Arc::new(File::open(&path).map_err(|e| format!("{}: {e}", path.display()))?);
    let expect = was.items.iter().map(|i| i.size).sum::<u64>() + (SLOT_MIB.iter().sum::<u64>() << 20);
    let mut job = job(&kit, &a.patches, a.rules.as_deref(), false, expect)?;
    // (what is below /private/var is the seed's, and that stays)
    if let Some(p) = was.trimmed.iter().find(|p| !p.starts_with("private/var/") && !job.rules.drops(&format!("/{p}"))) {
        return Err(format!("this version keeps /{p}, which the set was made without: only Set up can bring it"));
    }
    progress(3, "Writing the system volume");
    job.trimmed = was.trimmed;
    // in the walk's order the seed's code comes where /private/var is; the trust cache is sorted, so that here is as good
    for (h, p) in was.seed_code {
        job.hashed(h, &p);
        job.seed_code.push((h, p));
    }
    job.again(&os, was.items)?;
    job.slots(&a.slots)?;
    finish(&kit, job, was.seed_entries, None)
}

/// Everything after the files: the volume's records, the trust cache, the lists, the undo file, the manifest last.
fn finish(kit: &Kit, job: Job, seed_entries: u64, cdhashes_to: Option<&Path>) -> Result<(), String> {
    let (out, uuid) = (kit.out, kit.uuid);
    let os = out.join("os.img");
    for path in job.patches.keys().chain(job.entitlements.keys()).chain(job.without.keys()) {
        if path != "*" && !job.folders.contains_key(path) && !job.cd_text.lines().any(|l| l.ends_with(&format!(" /{path}"))) {
            say(&format!("ios7-note patches name /{path}, which was not signed"));
        }
    }
    let Job { img, nodes, cdhashes, cd_text, dropped, mut trimmed, seed_code, items, patched, .. } = job;
    for d in &dropped {
        say(&format!("ios7-note left out {d}"));
    }

    progress(82, "Writing the volume's records");
    let mut cuuid: [u8; 16] = Sha256::digest([b"asoft ios7 container".as_slice(), &uuid].concat())[..16].try_into().unwrap();
    cuuid[6] = cuuid[6] & 0x0f | 0x40;
    cuuid[8] = cuuid[8] & 0x3f | 0x80;
    let entries = nodes.len();
    let spec = VolumeSpec { name: VOLUME_NAME.into(), uuid, container_uuid: cuuid, time: MTIME * 1_000_000_000, root_mode: 0o755, root_uid: 0, root_gid: 0, root_xattrs: Vec::new() };
    let made = img.finish(&spec, nodes)?;

    // the Data store's empty file system: iOS 7 has no newfs_apfs for the kernel to run on a new store (the engine writes this one)
    let id = |what: &str| -> [u8; 16] {
        let mut u: [u8; 16] = Sha256::digest([what.as_bytes(), &uuid].concat())[..16].try_into().unwrap();
        u[6] = u[6] & 0x0f | 0x40;
        u[8] = u[8] & 0x3f | 0x80;
        u
    };
    let data_spec = VolumeSpec { name: "Data".into(), uuid: id("asoft ios7 data volume"), container_uuid: id("asoft ios7 data container"), time: MTIME * 1_000_000_000, root_mode: 0o755, root_uid: 0, root_gid: 0, root_xattrs: Vec::new() };
    let blank = apfs::blank_blocks(out.join("data.container.new").to_str().ok_or("the set's folder has a name that is not UTF-8")?, &data_spec)?;
    write(&out.join("data.container"), &blank)?;

    let trust = trust_cache(&cdhashes);
    write(&out.join("trust/static.trustcache"), &trust)?;
    if let Some(p) = cdhashes_to {
        write(p, cd_text.as_bytes())?;
    }
    write(&out.join("overlay/userland/xnuhost.conf"), XNUHOST_CONF)?;

    progress(88, "Hashing the set");
    let os_hash = hash_file(&os)?;
    write(&out.join("os.img.hashes"), &hash_list(&os_hash))?;
    let code = cdhashes.len();
    trimmed.sort_unstable();
    let left_out = trimmed.len();
    let undo = Undo { os_size: os_hash.size, os_sha256: os_hash.whole, seed_entries, trimmed, seed_code, items };
    undo.write(&out.join(undo::NAME))?;
    let manifest = manifest(kit, &os_hash, seed_entries)?;
    // on the disk before anything says so: an update renames these over the set's
    for f in ["os.img", "os.img.hashes", "data.container", "trust/static.trustcache", "overlay/userland/xnuhost.conf"] {
        File::open(out.join(f)).and_then(|f| f.sync_all()).map_err(|e| format!("{f}: {e}"))?;
    }
    write(&out.join("manifest.json"), manifest.as_bytes())?;
    say(&format!(
        "ios7-set {entries} entries, {seed_entries} in data.seed, {} trimmed, {patched} patched, {} CDHashes; os.img {} MB, {} MB used ({} MB of file data, {} tree nodes), volume {}",
        left_out,
        code,
        (made.blocks * apfs::BS as u64) >> 20,
        (made.used * apfs::BS as u64) >> 20,
        (made.data_blocks * apfs::BS as u64) >> 20,
        made.fs_nodes,
        kit.volume_uuid.to_uppercase(),
    ));
    progress(100, "Done");
    Ok(())
}

/// mkset7.sh's manifest.json.
fn manifest(kit: &Kit, os: &Hashed, seed_entries: u64) -> Result<String, String> {
    let s = |v: &str| Value::str(v);
    let n = |v: u64| Value::from(v);
    let dict = |d: Vec<(&str, Value)>| Value::Dict(d.into_iter().map(|(k, v)| (k.to_string(), v)).collect());
    let file = |path: &str, h: &Hashed, role: &str, extra: Vec<(&str, Value)>| {
        let mut d = vec![("path", s(path)), ("size", n(h.size)), ("sha256", Value::str(h.sha256.clone())), ("role", s(role))];
        d.extend(extra);
        dict(d)
    };
    let h = |p: &str| hash_file(&kit.out.join(p));
    let volume = dict(vec![("name", s(VOLUME_NAME)), ("uuid", Value::str(kit.volume_uuid.to_uppercase()))]);
    let files = vec![
        file("os.img", os, "os", vec![("format", s("apfs-raw")), ("read_only", Value::Bool(true)), ("hashes", s("os.img.hashes")), ("apfs", dict(vec![("volumes", Value::List(vec![volume]))]))]),
        file("os.img.hashes", &h("os.img.hashes")?, "hashes", vec![]),
        file("data.seed", &hash_file(&kit.seed.join("data.seed"))?, "data-seed", vec![("format", s("tar")), ("root", s("/private/var")), ("entries", n(seed_entries))]),
        file("data.container", &h("data.container")?, "data-container", vec![("format", s("apfs-blocks"))]),
        file("trust/static.trustcache", &h("trust/static.trustcache")?, "trust-static", vec![("format", s("img4-payload"))]),
        file("overlay/userland/xnuhost.conf", &h("overlay/userland/xnuhost.conf")?, "overlay", vec![]),
    ];
    let data = dict(vec![
        ("seed", s("data.seed")),
        ("volume_uuid", s("00000000-0000-0000-0000-000000000000")),
        ("volume_name", s("Data")),
        ("case_sensitive", Value::Bool(true)),
        ("store_gib", n(16)),
    ]);
    let mut doc = vec![
        ("format", n(1)),
        ("name", s("oneios-image")),
        ("id", Value::str(kit.set_id.to_string())),
        ("os", s("iOS")),
        ("version", s("7.1.2")),
        ("build", s("11D257")),
        ("device", s("iPhone6,1")),
        ("board", s("n51ap")),
        ("arch", s("arm64")),
        ("chip_id", n(0x8960)),
        ("board_id", n(0)),
        ("chunk", n(1 << 20)),
        ("data", data),
        ("kernel", Value::Null),
        ("files", Value::List(files)),
    ];
    // which kit made it, for a later version of the app to compare its own with
    if let Some(k) = kit.sha256 {
        doc.push(("setup", dict(vec![("kit_sha256", s(k)), ("undo", s(undo::NAME))])));
    }
    Ok(pyjson::dumps(&dict(doc), Some(2), false))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rules_as_hfsbuild_reads_them() {
        let r = Rules::parse("# c\ndrop /a/b\ndrop /f/STHeiti-*\ndrop /t/TextInput_*.bundle\nkeep /t/TextInput_en.bundle\nkeep */Info.plist\n").unwrap();
        assert!(r.drops("/a/b") && r.drops("/a/b/c") && !r.drops("/a/bc"));
        assert!(r.drops("/f/STHeiti-Light.ttc") && !r.drops("/f/Other"));
        assert!(r.drops("/t/TextInput_fr.bundle/x") && !r.drops("/t/TextInput_en.bundle/x"));
        assert!(!r.drops("/a/b/Info.plist"));
        assert!(glob(b"a[0-9]c", b"a5c") && !glob(b"a[!0-9]c", b"a5c") && glob(b"*x*", b"aaxbb"));
        Rules::parse(TRIM_RULES).unwrap();
    }

    #[test]
    fn a_run_of_hashes_and_kept_pieces_patches_like_one_of_bytes() {
        let original: Vec<u8> = (0..32).collect();
        let sha: String = Sha256::digest(&original[8..16]).iter().map(|b| format!("{b:02x}")).collect();
        // the new bytes: two of its own, then the original's bytes 4..8, then two more
        let table = format!(r#"{{"files": {{"f": {{"runs": [[8, {{"len": 8, "sha256": "{sha}"}}, ["aabb", [4, 4], "ccdd"], "w"]]}}}}}}"#);
        let runs = parse_patches(&table).unwrap().remove("f").unwrap();
        let mut c = Content::plain(Src::Mem(original.clone()));
        sign::apply_patches(&mut c, &runs).unwrap();
        assert_eq!(c.read(8, 8).unwrap(), [0xaa, 0xbb, 12, 13, 14, 15, 0xcc, 0xdd]);
        let mut other = Content::plain(Src::Mem(vec![0; 32]));
        assert!(sign::apply_patches(&mut other, &runs).unwrap_err().contains("other bytes"));
        // the pieces must add up to the run's length, and keep only what the run has
        for new in [r#"["aabb"]"#, r#"["aabb", [6, 4], "ccdd"]"#] {
            let t = format!(r#"{{"files": {{"f": {{"runs": [[8, {{"len": 8, "sha256": "{sha}"}}, {new}, "w"]]}}}}}}"#);
            let runs = parse_patches(&t).unwrap().remove("f").unwrap();
            assert!(sign::apply_patches(&mut Content::plain(Src::Mem(original.clone())), &runs).is_err(), "{new}");
        }
    }

    #[test]
    fn uuids() {
        assert_eq!(parse_uuid("00112233-4455-6677-8899-AABBCCDDEEFF").unwrap()[15], 0xff);
        assert!(parse_uuid("0011").is_err());
    }

    #[test]
    fn the_trust_cache_is_sorted_and_without_doubles() {
        let t = trust_cache(&[([2; 20], 2), ([1; 20], 2), ([2; 20], 2)]);
        assert_eq!(t[0], 0x30);
        assert_eq!(t.windows(4).filter(|w| *w == [2, 2, 2, 2]).count() > 0, true);
        let at = t.len() - 48;
        assert_eq!(&t[at..at + 20], &[1; 20]);
        assert_eq!(u32::from_le_bytes(t[at - 4..at].try_into().unwrap()), 2);
    }
}
