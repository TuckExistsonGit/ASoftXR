//! userland/roottweak/tree.py in Rust: a folder that stands for a volume of the guest, and the record of what was changed in it.
//! Paths are the guest's, relative to the volume's top. A symbolic link inside the tree is followed inside the tree (an absolute
//! target is taken from the tree's top). Every change is recorded with the owner and mode the guest needs (tweaks.manifest.json).
//!
//! Only the Data tree is written here (the sealed layout never writes the OS volume); the OS volume is read through `OsRoot`
//! (an APFS image, or a folder for the tests).

use crate::plist::{self, P};
use oneios_common::pyjson::Value;
use sha2::{Digest, Sha256};
use std::collections::BTreeMap;
use std::fs;
use std::os::unix::fs::{MetadataExt, PermissionsExt};
use std::path::{Path, PathBuf};

pub const ROOT: (u32, u32) = (0, 0);
pub const MOBILE: (u32, u32) = (501, 501);
const MAX_LINKS: usize = 40;

pub type R<T> = Result<T, String>;

/// What the tweaks changed: one entry per path and volume, the last change of a path wins.
#[derive(Default)]
pub struct Manifest {
    pub entries: BTreeMap<(String, String), Vec<(String, Value)>>,
}

impl Manifest {
    #[allow(clippy::too_many_arguments)]
    pub fn record(
        &mut self,
        volume: &str,
        path: &str,
        kind: &str,
        owner: Option<(u32, u32)>,
        mode: Option<u32>,
        sha_size: Option<(String, usize)>,
        target: Option<&str>,
        tweak: Option<&str>,
    ) {
        let mut e: Vec<(String, Value)> = vec![("volume".into(), Value::str(volume)), ("path".into(), Value::str(path)), ("type".into(), Value::str(kind))];
        if let Some((u, g)) = owner {
            e.push(("uid".into(), Value::from(u)));
            e.push(("gid".into(), Value::from(g)));
        }
        if let Some(m) = mode {
            e.push(("mode".into(), Value::str(format!("{m:04o}"))));
        }
        if let Some((sha, size)) = sha_size {
            e.push(("sha256".into(), Value::str(sha)));
            e.push(("size".into(), Value::from(size)));
        }
        if let Some(t) = target {
            e.push(("target".into(), Value::str(t)));
        }
        if let Some(t) = tweak {
            if !t.is_empty() {
                e.push(("tweak".into(), Value::str(t)));
            }
        }
        self.entries.insert((volume.to_string(), path.to_string()), e);
    }

    pub fn sorted(&self) -> Vec<Value> {
        self.entries.values().map(|e| Value::Dict(e.clone())).collect()
    }
}

/// The OS volume as the sealed layout reads it: plists, existence, folder listings.
pub trait OsRoot {
    fn read(&self, path: &str) -> R<Option<Vec<u8>>>;
    fn exists(&self, path: &str) -> R<bool>;
    /// The names in a folder, sorted (empty for a path that is not a folder).
    fn listdir(&self, path: &str) -> R<Vec<String>>;
    fn describe(&self) -> String;

    fn read_plist(&self, path: &str) -> R<Option<P>> {
        match self.read(path)? {
            None => Ok(None),
            Some(b) => plist::parse(&b).map(Some).map_err(|e| format!("root:{path}: not a property list ({e})")),
        }
    }
}

/// A folder as the OS volume (the tests'; links are followed inside it).
pub struct DirRoot(pub Tree);

impl OsRoot for DirRoot {
    fn read(&self, path: &str) -> R<Option<Vec<u8>>> {
        if !self.0.exists(path)? {
            return Ok(None);
        }
        self.0.read(path).map(Some)
    }
    fn exists(&self, path: &str) -> R<bool> {
        self.0.exists(path)
    }
    fn listdir(&self, path: &str) -> R<Vec<String>> {
        self.0.listdir(path)
    }
    fn describe(&self) -> String {
        self.0.top.display().to_string()
    }
}

pub struct Tree {
    pub top: PathBuf,
    pub volume: String,
    pub readonly: bool,
    pub tweak: Option<String>,
}

fn is_link(p: &Path) -> bool {
    fs::symlink_metadata(p).map(|m| m.file_type().is_symlink()).unwrap_or(false)
}

impl Tree {
    pub fn new(top: &Path, volume: &str, readonly: bool) -> R<Tree> {
        let top = fs::canonicalize(top).map_err(|_| format!("{}: not a directory", top.display()))?;
        if !top.is_dir() {
            return Err(format!("{}: not a directory", top.display()));
        }
        Ok(Tree { top, volume: volume.to_string(), readonly, tweak: None })
    }

    /// The host path of a guest path, links followed inside the tree.
    pub fn host_with(&self, path: &str, follow_last: bool) -> R<PathBuf> {
        let mut parts: Vec<String> = path.split('/').filter(|p| !p.is_empty() && *p != ".").map(String::from).collect();
        let mut done: Vec<String> = Vec::new();
        let mut links = 0;
        while !parts.is_empty() {
            let part = parts.remove(0);
            if part == ".." {
                done.pop();
                continue;
            }
            let mut here = self.top.clone();
            for d in &done {
                here.push(d);
            }
            here.push(&part);
            if is_link(&here) && (!parts.is_empty() || follow_last) {
                links += 1;
                if links > MAX_LINKS {
                    return Err(format!("{path}: too many symbolic links"));
                }
                let target = fs::read_link(&here).map_err(|e| e.to_string())?.to_string_lossy().into_owned();
                if target.starts_with('/') {
                    done.clear();
                }
                let mut np: Vec<String> = target.split('/').filter(|p| !p.is_empty() && *p != ".").map(String::from).collect();
                np.extend(parts);
                parts = np;
                continue;
            }
            done.push(part);
        }
        let mut out = self.top.clone();
        for d in &done {
            out.push(d);
        }
        Ok(out)
    }

    pub fn host(&self, path: &str) -> R<PathBuf> {
        self.host_with(path, true)
    }

    pub fn exists(&self, path: &str) -> R<bool> {
        Ok(self.host(path)?.exists())
    }

    pub fn lexists(&self, path: &str) -> R<bool> {
        Ok(fs::symlink_metadata(self.host_with(path, false)?).is_ok())
    }

    pub fn isdir(&self, path: &str) -> R<bool> {
        Ok(self.host(path)?.is_dir())
    }

    pub fn isfile(&self, path: &str) -> R<bool> {
        Ok(self.host(path)?.is_file())
    }

    pub fn listdir(&self, path: &str) -> R<Vec<String>> {
        let h = self.host(path)?;
        if !h.is_dir() {
            return Ok(Vec::new());
        }
        let mut v: Vec<String> = fs::read_dir(&h).map_err(|e| e.to_string())?.flatten().map(|e| e.file_name().to_string_lossy().into_owned()).collect();
        v.sort_by(|a, b| a.as_bytes().cmp(b.as_bytes()));
        Ok(v)
    }

    pub fn read(&self, path: &str) -> R<Vec<u8>> {
        fs::read(self.host(path)?).map_err(|e| format!("{}:{path}: {e}", self.volume))
    }

    /// The property list at `path`; None where there is no file. A file that is no plist is an error: it is never written over.
    pub fn read_plist(&self, path: &str) -> R<Option<P>> {
        if !self.exists(path)? {
            return Ok(None);
        }
        plist::parse(&self.read(path)?).map(Some).map_err(|e| format!("{}:{path}: not a property list ({e})", self.volume))
    }

    fn writable(&self, path: &str) -> R<()> {
        if self.readonly {
            return Err(format!("{}:{path}: this volume is read-only in this layout", self.volume));
        }
        Ok(())
    }

    fn own(&self, host: &Path, mode: Option<u32>) {
        // (the owner is not set: a tool that is not root cannot, and the seed's owners come from the manifest and the copy's records)
        if let Some(m) = mode {
            if !is_link(host) {
                let _ = fs::set_permissions(host, fs::Permissions::from_mode(m));
            }
        }
    }

    /// Makes `path` and its missing parents. Only what is made here is recorded, with `owner` and `mode`; a folder that exists keeps
    /// what it has unless it is `path` itself.
    pub fn mkdir(&self, mf: &mut Manifest, path: &str, owner: (u32, u32), mode: u32) -> R<()> {
        self.writable(path)?;
        let parts: Vec<&str> = path.split('/').filter(|p| !p.is_empty()).collect();
        for i in 1..=parts.len() {
            let sub = parts[..i].join("/");
            let host = self.host(&sub)?;
            let last = i == parts.len();
            if !host.is_dir() {
                fs::create_dir_all(&host).map_err(|e| format!("{}:{sub}: {e}", self.volume))?;
                self.own(&host, Some(if last { mode } else { 0o755 }));
                mf.record(&self.volume, &sub, "dir", Some(if last { owner } else { ROOT }), Some(if last { mode } else { 0o755 }), None, None, self.tweak.as_deref());
            } else if last {
                self.own(&host, Some(mode));
                mf.record(&self.volume, &sub, "dir", Some(owner), Some(mode), None, None, self.tweak.as_deref());
            }
        }
        Ok(())
    }

    /// Writes a file. True when the content changed.
    pub fn write(&self, mf: &mut Manifest, path: &str, data: &[u8], owner: (u32, u32), mode: u32, parent_owner: Option<(u32, u32)>) -> R<bool> {
        self.writable(path)?;
        let parent = Path::new(path).parent().map(|p| p.to_string_lossy().into_owned()).unwrap_or_default();
        if !parent.is_empty() && !self.isdir(&parent)? {
            self.mkdir(mf, &parent, parent_owner.unwrap_or(owner), 0o755)?;
        }
        let host = self.host(path)?;
        let mut changed = true;
        if host.is_file() && !is_link(&host) {
            changed = fs::read(&host).map(|c| c != data).unwrap_or(true);
        }
        if changed {
            let mut tmp = host.clone().into_os_string();
            tmp.push(".oneios-tmp");
            let tmp = PathBuf::from(tmp);
            fs::write(&tmp, data).map_err(|e| format!("{}:{path}: {e}", self.volume))?;
            fs::rename(&tmp, &host).map_err(|e| format!("{}:{path}: {e}", self.volume))?;
        }
        self.own(&host, Some(mode));
        let sha = crate::kernel::hex_of(&Sha256::digest(data));
        mf.record(&self.volume, path, "file", Some(owner), Some(mode), Some((sha, data.len())), None, self.tweak.as_deref());
        Ok(changed)
    }

    pub fn write_plist(&self, mf: &mut Manifest, path: &str, value: &P, owner: (u32, u32), mode: u32, binary: bool, parent_owner: Option<(u32, u32)>) -> R<bool> {
        let bytes = if binary { plist::dumps_binary(value) } else { plist::dumps_xml(value)? };
        self.write(mf, path, &bytes, owner, mode, parent_owner)
    }

    /// Sets `values` in the dictionary at `path`, keeping its other keys. The keys that changed.
    pub fn merge_plist(&self, mf: &mut Manifest, path: &str, values: &[(String, P)], owner: (u32, u32), mode: u32, binary: bool, parent_owner: Option<(u32, u32)>) -> R<Vec<String>> {
        let mut have = self.read_plist(path)?.unwrap_or(P::Dict(Vec::new()));
        if !matches!(have, P::Dict(_)) {
            return Err(format!("{}:{path}: not a dictionary", self.volume));
        }
        let mut changed: Vec<String> = Vec::new();
        for (k, v) in values {
            let differs = match have.get(k) {
                None => true,
                Some(old) => !same_plist(old, v),
            };
            if differs {
                changed.push(k.clone());
            }
        }
        changed.sort();
        for (k, v) in values {
            have.set(k, v.clone());
        }
        self.write_plist(mf, path, &have, owner, mode, binary, parent_owner)?;
        Ok(changed)
    }

    /// Removes a file or link. True when there was one.
    pub fn remove(&self, mf: &mut Manifest, path: &str) -> R<bool> {
        self.writable(path)?;
        let host = self.host_with(path, false)?;
        let Ok(md) = fs::symlink_metadata(&host) else { return Ok(false) };
        if md.is_dir() {
            return Err(format!("{}:{path}: a directory is not removed", self.volume));
        }
        fs::remove_file(&host).map_err(|e| e.to_string())?;
        mf.record(&self.volume, path, "removed", None, None, None, None, self.tweak.as_deref());
        Ok(true)
    }

    /// Copies a host file to `path`; the mode is the source's executable bit unless given.
    pub fn copy_in_file(&self, mf: &mut Manifest, source: &Path, path: &str, owner: (u32, u32), mode: Option<u32>) -> R<()> {
        self.writable(path)?;
        let md = fs::symlink_metadata(source).map_err(|e| format!("{}: {e}", source.display()))?;
        if md.file_type().is_symlink() {
            return Err(format!("{}: a symbolic link is not copied", source.display()));
        }
        if !md.is_file() {
            return Err(format!("{}: not a regular file", source.display()));
        }
        let data = fs::read(source).map_err(|e| e.to_string())?;
        let mode = mode.unwrap_or(if md.mode() & 0o100 != 0 { 0o755 } else { 0o644 });
        self.write(mf, path, &data, owner, mode, None)?;
        Ok(())
    }
}

/// Python's `have[k] != v or type(have[k]) is not type(v)` negated: equal and of the same type (so True is not 1), dictionaries
/// equal whatever their order.
pub fn same_plist(a: &P, b: &P) -> bool {
    match (a, b) {
        (P::Dict(x), P::Dict(y)) => x.len() == y.len() && x.iter().all(|(k, v)| y.iter().any(|(k2, v2)| k == k2 && same_plist(v, v2))),
        (P::Array(x), P::Array(y)) => x.len() == y.len() && x.iter().zip(y).all(|(p, q)| same_plist(p, q)),
        _ => a == b,
    }
}
