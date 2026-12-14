//! `tree-copy` straight from the APFS image: what `imagetool.py tree-copy SRC DST META` did over an apfs-fuse mount of the OS volume
//! (setup/phone/jobs/hosted27-seed.sh and hostedmac-seed.sh), with no mount and no FUSE: the folder tree below SUBDIR of the volume
//! is read from the image's own records (oneios-image's ApfsTree) and written to DST, and META records what a copy made by an ordinary
//! user loses (owner, mode, time, xattrs), in the form seed-pack reads.
//!
//! What the mount showed, and what is read here instead:
//!   names, folders, the order            the records' directory entries, each folder's names sorted as Python sorts a str
//!   type and mode (m)                    the inode's mode; only folders, files and symbolic links are copied (others: skipped)
//!   owner (u, g)                         the inode (apfs-fuse showed it as stored)
//!   time (s)                             the inode's modification time as int(st_mtime): Python's float of sec + 1e-9 * nsec
//!   xattrs (x)                           every attribute but the three that only say how APFS stores an entry (decmpfs, the resource fork,
//!                                        the link target); the name as Linux lists a FUSE volume's ("user." in front unless it names
//!                                        com.apple.*); the value base64
//!   a file's content                     the data stream, or the decoded decmpfs data (LZVN, LZFSE, zlib, LZBITMAP), a hole as zeros
//!   a link's target                      the com.apple.fs.symlink attribute up to its NUL
//! DST gets mode 0600 files, mode 0700 folders and each file's time set to META's s, as tree-copy leaves them.

use oneios_common::pyjson::{self, Value};
use oneios_image::apfs::{ApfsTree, Rec};
use rayon::prelude::*;
use std::collections::HashMap;
use std::fs::{self, File};
use std::io::{BufWriter, Write};
use std::os::unix::fs::{DirBuilderExt, OpenOptionsExt, PermissionsExt};
use std::os::unix::io::AsRawFd;
use std::path::{Path, PathBuf};

const DROP_XATTRS: [&str; 3] = ["com.apple.decmpfs", "com.apple.ResourceFork", "com.apple.fs.symlink"];
const S_IFMT: u32 = 0o170000;
const S_IFDIR: u32 = 0o040000;
const S_IFREG: u32 = 0o100000;
const S_IFLNK: u32 = 0o120000;

#[derive(Debug)]
struct Item {
    rel: String,
    id: u64,
    kind: char,
    mode: u32,
    uid: u32,
    gid: u32,
    mtime: i64,
    x: Vec<(String, String)>,
    /// A link's target.
    target: Option<String>,
}

impl Item {
    /// The entry as tree-copy's meta file has it (its keys in its order: the type first for the top entry, last for the others).
    fn value(&self, top: bool) -> Value {
        let mut d: Vec<(String, Value)> = Vec::with_capacity(6);
        let kind = ("t".to_string(), Value::Str(self.kind.to_string()));
        if top {
            d.push(kind.clone());
        }
        d.push(("m".into(), Value::from(self.mode)));
        d.push(("u".into(), Value::from(self.uid)));
        d.push(("g".into(), Value::from(self.gid)));
        d.push(("s".into(), Value::from(self.mtime)));
        if !self.x.is_empty() {
            d.push(("x".into(), Value::Dict(self.x.iter().map(|(k, v)| (k.clone(), Value::str(v))).collect())));
        }
        if !top {
            d.push(kind);
        }
        Value::Dict(d)
    }
}

/// `int(st.st_mtime)` for a time in nanoseconds: Python makes the float `sec + 1e-9 * nsec` and cuts it towards zero.
pub fn int_mtime(ns: u64) -> i64 {
    let (sec, nsec) = ((ns / 1_000_000_000) as i64, (ns % 1_000_000_000) as i64);
    (sec as f64 + 1e-9 * nsec as f64) as i64
}

/// The name a FUSE volume's attribute has in Linux's listing, as tree-copy records it: apfs-fuse lists them under "user.", which
/// `_xattrs` takes off for the names that mention com.apple.
pub fn linux_xattr_name(name: &str) -> String {
    if name.contains("com.apple") {
        name.to_string()
    } else {
        format!("user.{name}")
    }
}

fn b64(data: &[u8]) -> String {
    use base64::Engine;
    base64::engine::general_purpose::STANDARD.encode(data)
}

fn open_err(image: &str, e: impl std::fmt::Display) -> String {
    format!("{image}: {e}")
}

/// What the copy made.
pub struct Done {
    pub entries: usize,
    pub skipped: Vec<String>,
    pub bytes: u64,
}

/// Reads the entries below `subdir` and the records' view of them.
fn read_items(tree: &ApfsTree, subdir: &str, image: &str) -> Result<(Item, Vec<Item>, Vec<String>), String> {
    let root = tree.find(subdir).map_err(|e| e.to_string())?.ok_or_else(|| format!("{image}: no /{} in the volume", subdir.trim_matches('/')))?;
    let walked = tree.walk(subdir).map_err(|e| e.to_string())?;
    let recs: HashMap<&str, &Rec> = walked.iter().map(|(rel, rec)| (rel.as_str(), rec)).collect();
    let mk = |rel: &str, id: u64, tree: &ApfsTree| -> Result<Option<Item>, String> {
        let st = tree.stat(id).map_err(|e| e.to_string())?;
        let kind = match (st.mode as u32) & S_IFMT {
            S_IFDIR => 'd',
            S_IFLNK => 'l',
            S_IFREG => 'f',
            _ => return Ok(None),
        };
        let rec = recs.get(rel).ok_or_else(|| format!("{image}: /{subdir}/{rel} has no record in the walk"))?;
        let mut x = Vec::new();
        for name in &rec.x {
            if DROP_XATTRS.contains(&name.as_str()) {
                continue;
            }
            if let Some(v) = tree.xattr(id, name).map_err(|e| e.to_string())? {
                x.push((linux_xattr_name(name), b64(&v)));
            }
        }
        let target = if kind == 'l' {
            let t = tree.xattr(id, "com.apple.fs.symlink").map_err(|e| e.to_string())?.unwrap_or_default();
            let end = t.iter().position(|b| *b == 0).unwrap_or(t.len());
            Some(String::from_utf8(t[..end].to_vec()).map_err(|_| format!("{image}: the target of /{subdir}/{rel} is not UTF-8"))?)
        } else {
            None
        };
        Ok(Some(Item { rel: rel.to_string(), id, kind, mode: st.mode as u32 & 0o7777, uid: st.uid, gid: st.gid, mtime: int_mtime(st.mtime), x, target }))
    };
    let top = mk(".", root, tree)?.ok_or_else(|| format!("{image}: /{} is not a folder", subdir.trim_matches('/')))?;
    if top.kind != 'd' {
        return Err(format!("{image}: /{} is not a folder", subdir.trim_matches('/')));
    }
    // the folders level by level, the names of each sorted as Python sorts a str (the order of the UTF-8 bytes)
    let mut items: Vec<Item> = Vec::new();
    let mut skipped: Vec<String> = Vec::new();
    let mut level: Vec<(String, u64)> = vec![(String::new(), root)];
    while !level.is_empty() {
        let listed: Vec<Result<Vec<(String, u64)>, String>> = level
            .par_iter()
            .map(|(_, id)| {
                let mut e = tree.list(*id).map_err(|e| e.to_string())?;
                e.sort_by(|a, b| a.name.cmp(&b.name));
                Ok(e.into_iter()
                    .map(|e| {
                        if e.name.contains('/') || e.name == "." || e.name == ".." || e.name.contains('\0') {
                            Err(format!("{image}: a name in the volume's records is not a file name: {:?}", e.name))
                        } else {
                            Ok((e.name, e.id))
                        }
                    })
                    .collect::<Result<Vec<_>, String>>()?)
            })
            .collect();
        let mut next = Vec::new();
        for ((rel_dir, _), names) in level.iter().zip(listed) {
            let names = names?;
            let made: Vec<Result<(String, u64, Option<Item>), String>> = names
                .par_iter()
                .map(|(name, id)| {
                    let rel = if rel_dir.is_empty() { name.clone() } else { format!("{rel_dir}/{name}") };
                    let it = mk(&rel, *id, tree)?;
                    Ok((rel, *id, it))
                })
                .collect();
            for m in made {
                let (rel, id, it) = m?;
                match it {
                    Some(it) => {
                        if it.kind == 'd' {
                            next.push((rel.clone(), id));
                        }
                        items.push(it);
                    }
                    None => skipped.push(rel),
                }
            }
        }
        level = next;
    }
    Ok((top, items, skipped))
}

fn set_time(f: &File, mtime: i64, path: &Path) -> Result<(), String> {
    let times = [libc::timespec { tv_sec: mtime as libc::time_t, tv_nsec: 0 }; 2];
    // Safety: the descriptor is open and `times` holds two timespecs.
    if unsafe { libc::futimens(f.as_raw_fd(), times.as_ptr()) } != 0 {
        return Err(format!("{}: {}", path.display(), std::io::Error::last_os_error()));
    }
    Ok(())
}

/// Copies the folder tree at @subdir of the image's volume @volume to @dst (empty or not there) and writes @meta.
/// @progress gets the bytes of file data written so far, now and then.
pub fn tree_copy(image: &str, volume: usize, subdir: &str, dst: &str, meta: &str, progress: &(dyn Fn(u64) + Sync)) -> Result<Done, String> {
    if fs::metadata(dst).is_ok() && fs::read_dir(dst).map_err(|e| format!("{dst}: {e}"))?.next().is_some() {
        return Err(format!("{dst}: not empty"));
    }
    fs::create_dir_all(dst).map_err(|e| format!("{dst}: {e}"))?;
    let tree = ApfsTree::open_volume(image, volume, false).map_err(|e| open_err(image, e))?;
    let (top, items, skipped) = read_items(&tree, subdir, image)?;
    let dstp = PathBuf::from(dst);
    // folders first, in the order they were found (a folder before what is in it)
    for it in items.iter().filter(|i| i.kind == 'd') {
        let p = dstp.join(&it.rel);
        fs::DirBuilder::new().mode(0o700).create(&p).map_err(|e| format!("{}: {e}", p.display()))?;
    }
    let done = std::sync::atomic::AtomicU64::new(0);
    let files: Vec<&Item> = items.iter().filter(|i| i.kind != 'd').collect();
    let res: Vec<Result<(), String>> = files
        .par_iter()
        .map(|it| {
            let p = dstp.join(&it.rel);
            match it.kind {
                'l' => std::os::unix::fs::symlink(it.target.as_deref().unwrap_or(""), &p).map_err(|e| format!("{}: {e}", p.display())),
                _ => {
                    let f = fs::OpenOptions::new().write(true).create(true).truncate(true).mode(0o600).open(&p).map_err(|e| format!("{}: {e}", p.display()))?;
                    let mut w = BufWriter::with_capacity(1 << 20, f);
                    let n = tree.write_file(it.id, &mut w).map_err(|e| e.to_string())?;
                    w.flush().map_err(|e| format!("{}: {e}", p.display()))?;
                    let f = w.into_inner().map_err(|e| format!("{}: {e}", p.display()))?;
                    f.set_permissions(fs::Permissions::from_mode(0o600)).map_err(|e| format!("{}: {e}", p.display()))?;
                    set_time(&f, it.mtime, &p)?;
                    let total = done.fetch_add(n, std::sync::atomic::Ordering::Relaxed) + n;
                    progress(total);
                    Ok(())
                }
            }
        })
        .collect();
    for r in res {
        r?;
    }
    let mut entries: Vec<(String, Value)> = Vec::with_capacity(items.len() + 1);
    entries.push((".".into(), top.value(true)));
    entries.extend(items.iter().map(|i| (i.rel.clone(), i.value(false))));
    let doc = Value::Dict(vec![
        ("entries".into(), Value::Dict(entries)),
        ("skipped".into(), Value::List(skipped.iter().map(Value::str).collect())),
    ]);
    fs::write(meta, pyjson::dumps(&doc, None, false)).map_err(|e| format!("{meta}: {e}"))?;
    Ok(Done { entries: items.len(), skipped, bytes: done.load(std::sync::atomic::Ordering::Relaxed) })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn mtime_is_pythons_int_of_the_float() {
        assert_eq!(int_mtime(1_600_000_000_000_000_000), 1_600_000_000);
        assert_eq!(int_mtime(1_600_000_000_500_000_000), 1_600_000_000);
        // one nanosecond below a second: the float rounds up to the next one, as Python's int(st_mtime) does
        assert_eq!(int_mtime(1_700_000_000_999_999_999), 1_700_000_001);
    }

    #[test]
    fn linux_names_of_attributes() {
        assert_eq!(linux_xattr_name("com.apple.rootless"), "com.apple.rootless");
        assert_eq!(linux_xattr_name("foo"), "user.foo");
    }

    #[test]
    fn the_meta_entry_has_the_keys_of_tree_copy_in_its_order() {
        let it = Item { rel: "a".into(), id: 5, kind: 'f', mode: 0o644, uid: 0, gid: 80, mtime: 12, x: vec![("com.apple.rootless".into(), "AA==".into())], target: None };
        assert_eq!(pyjson::dumps(&it.value(false), None, false), "{\"m\": 420, \"u\": 0, \"g\": 80, \"s\": 12, \"x\": {\"com.apple.rootless\": \"AA==\"}, \"t\": \"f\"}");
        assert_eq!(pyjson::dumps(&it.value(true), None, false), "{\"t\": \"f\", \"m\": 420, \"u\": 0, \"g\": 80, \"s\": 12, \"x\": {\"com.apple.rootless\": \"AA==\"}}");
    }
}
