//! HFS+ / HFSX, read only: what iOS 7's root volume holds (catalog, inline extended attributes, forks with their overflow extents,
//! decmpfs types 3 and 4). Layouts: Apple's TN1150.

use std::collections::HashMap;
use std::fs::File;
use std::io::Read;
use std::os::unix::fs::FileExt;
use std::sync::Arc;

/// The volume's root folder.
pub const ROOT_ID: u32 = 2;

pub fn be16(d: &[u8], at: usize) -> u16 {
    u16::from_be_bytes([d[at], d[at + 1]])
}
pub fn be32(d: &[u8], at: usize) -> u32 {
    u32::from_be_bytes([d[at], d[at + 1], d[at + 2], d[at + 3]])
}
pub fn be64(d: &[u8], at: usize) -> u64 {
    (be32(d, at) as u64) << 32 | be32(d, at + 4) as u64
}

/// A fork's place in the image: byte ranges in order, and its logical size.
#[derive(Clone)]
pub struct Fork {
    pub file: Arc<File>,
    pub runs: Vec<(u64, u64)>,
    pub size: u64,
}

impl Fork {
    pub fn read_at(&self, mut off: u64, mut buf: &mut [u8]) -> Result<(), String> {
        if off + buf.len() as u64 > self.size {
            return Err("a read past the end of a fork".into());
        }
        for (at, len) in &self.runs {
            if buf.is_empty() {
                break;
            }
            if off >= *len {
                off -= len;
                continue;
            }
            let n = (len - off).min(buf.len() as u64) as usize;
            self.file.read_exact_at(&mut buf[..n], at + off).map_err(|e| format!("reading the HFS+ image: {e}"))?;
            buf = &mut buf[n..];
            off = 0;
        }
        if buf.is_empty() {
            Ok(())
        } else {
            Err("a fork has fewer blocks than its size".into())
        }
    }

    pub fn all(&self) -> Result<Vec<u8>, String> {
        let mut v = vec![0u8; usize::try_from(self.size).map_err(|_| "a fork too large".to_string())?];
        self.read_at(0, &mut v)?;
        Ok(v)
    }
}

/// One catalog record that is a folder or a file.
pub struct Entry {
    pub name: String,
    pub folder: bool,
    pub id: u32,
    /// The record: 88 bytes of a folder, 248 of a file.
    pub rec: Box<[u8]>,
}

impl Entry {
    /// (owner, group, mode, special)
    pub fn bsd(&self) -> (u32, u32, u16, u32) {
        (be32(&self.rec, 32), be32(&self.rec, 36), be16(&self.rec, 42), be32(&self.rec, 44))
    }
}

pub struct Volume {
    file: Arc<File>,
    block: u64,
    len: u64,
    /// fork extents past the first eight, by (file id, fork type)
    overflow: HashMap<(u32, u8), Vec<(u32, u32, u32)>>,
    /// parent id -> its folders and files
    pub children: HashMap<u32, Vec<Entry>>,
    /// file id -> inline attributes
    pub xattrs: HashMap<u32, Vec<(String, Vec<u8>)>>,
}

impl Volume {
    pub fn open(path: &str) -> Result<Volume, String> {
        let file = File::open(path).map_err(|e| format!("{path}: {e}"))?;
        let len = file.metadata().map_err(|e| format!("{path}: {e}"))?.len();
        let mut vh = [0u8; 512];
        file.read_exact_at(&mut vh, 1024).map_err(|e| format!("{path}: {e}"))?;
        if &vh[..2] != b"H+" && &vh[..2] != b"HX" {
            return Err(format!("{path}: not an HFS+ volume"));
        }
        let block = be32(&vh, 40) as u64;
        if !block.is_power_of_two() || !(512..=1 << 20).contains(&block) {
            return Err(format!("{path}: a block size of {block}"));
        }
        let mut v = Volume { file: Arc::new(file), block, len, overflow: HashMap::new(), children: HashMap::new(), xattrs: HashMap::new() };
        // the extents file first: its own forks are in the header only
        let extents = v.fork(&vh[192..272], 3, 0)?;
        if extents.size > 0 {
            let mut over: HashMap<(u32, u8), Vec<(u32, u32, u32)>> = HashMap::new();
            leaf_records(&extents, |key, data| {
                if key.len() < 12 || data.len() < 64 {
                    return Err("a short extents record".into());
                }
                let (kind, id, start) = (key[2], be32(key, 4), be32(key, 8));
                let list = over.entry((id, kind)).or_default();
                let mut at = start;
                for i in 0..8 {
                    let (s, c) = (be32(data, 8 * i), be32(data, 8 * i + 4));
                    if c != 0 {
                        list.push((at, s, c));
                        at = at.saturating_add(c);
                    }
                }
                Ok(())
            })?;
            for l in over.values_mut() {
                l.sort_unstable();
            }
            v.overflow = over;
        }
        let catalog = v.fork(&vh[272..352], 4, 0)?;
        let mut children: HashMap<u32, Vec<Entry>> = HashMap::new();
        leaf_records(&catalog, |key, data| {
            if key.len() < 8 || data.len() < 2 {
                return Err("a short catalog record".into());
            }
            let parent = be32(key, 2);
            let folder = match be16(data, 0) {
                1 => true,
                2 => false,
                _ => return Ok(()),
            };
            let size = if folder { 88 } else { 248 };
            if data.len() < size {
                return Err("a short catalog record".into());
            }
            let name = utf16(key, 8, be16(key, 6) as usize)?;
            children.entry(parent).or_default().push(Entry { name, folder, id: be32(data, 8), rec: data[..size].into() });
            Ok(())
        })?;
        v.children = children;
        let attrs = v.fork(&vh[352..432], 8, 0)?;
        if attrs.size > 0 {
            let mut xattrs: HashMap<u32, Vec<(String, Vec<u8>)>> = HashMap::new();
            leaf_records(&attrs, |key, data| {
                if key.len() < 14 || data.len() < 16 {
                    return Err("a short attribute record".into());
                }
                let id = be32(key, 4);
                let name = utf16(key, 14, be16(key, 12) as usize)?;
                if be32(data, 0) != 0x10 {
                    return Err(format!("an extended attribute that is not inline: {name} of file {id}"));
                }
                let n = be32(data, 12) as usize;
                let value = data.get(16..16 + n).ok_or("an attribute longer than its record")?;
                xattrs.entry(id).or_default().push((name, value.to_vec()));
                Ok(())
            })?;
            v.xattrs = xattrs;
        }
        Ok(v)
    }

    /// The fork an 80-byte fork record describes (`kind` 0: the data fork, 0xff: the resource fork).
    pub fn fork(&self, raw: &[u8], id: u32, kind: u8) -> Result<Fork, String> {
        let size = be64(raw, 0);
        let total = be32(raw, 12) as u64;
        let mut runs = Vec::new();
        let mut have = 0u64;
        let mut add = |start: u32, count: u32, have: &mut u64| -> Result<(), String> {
            let (at, n) = (start as u64 * self.block, count as u64 * self.block);
            if at.checked_add(n).is_none_or(|end| end > self.len) {
                return Err(format!("file {id}: an extent outside the image"));
            }
            runs.push((at, n));
            *have += count as u64;
            Ok(())
        };
        for i in 0..8 {
            let (s, c) = (be32(raw, 16 + 8 * i), be32(raw, 20 + 8 * i));
            if c != 0 && have < total {
                add(s, c, &mut have)?;
            }
        }
        if have < total {
            for &(first, s, c) in self.overflow.get(&(id, kind)).map(Vec::as_slice).unwrap_or(&[]) {
                if first as u64 == have && have < total {
                    add(s, c, &mut have)?;
                }
            }
        }
        if have < total || have * self.block < size {
            return Err(format!("file {id}: a fork with missing extents"));
        }
        Ok(Fork { file: self.file.clone(), runs, size })
    }
}

fn utf16(d: &[u8], at: usize, n: usize) -> Result<String, String> {
    let raw = d.get(at..at + 2 * n).ok_or("a name longer than its record")?;
    let units: Vec<u16> = raw.chunks_exact(2).map(|c| u16::from_be_bytes([c[0], c[1]])).collect();
    String::from_utf16(&units).map_err(|_| "a name that is not UTF-16".to_string())
}

/// Every leaf record of the B-tree in `fork`, in order: (key with its length word, data).
fn leaf_records(fork: &Fork, mut f: impl FnMut(&[u8], &[u8]) -> Result<(), String>) -> Result<(), String> {
    let mut head = vec![0u8; 512];
    fork.read_at(0, &mut head)?;
    let first = be32(&head, 24);
    let size = be16(&head, 32) as usize;
    if !size.is_power_of_two() || size < 512 {
        return Err(format!("a B-tree node size of {size}"));
    }
    let total = fork.size / size as u64;
    let mut node = vec![0u8; size];
    let (mut i, mut seen) = (first, 0u64);
    while i != 0 {
        seen += 1;
        if i as u64 >= total || seen > total {
            return Err("a damaged B-tree leaf chain".into());
        }
        fork.read_at(i as u64 * size as u64, &mut node)?;
        if node[8] != 0xff {
            return Err("a node in the leaf chain is not a leaf".into());
        }
        let n = be16(&node, 10) as usize;
        for r in 0..n {
            let off = be16(&node, size - 2 * (r + 1)) as usize;
            let end = be16(&node, size - 2 * (r + 2)) as usize;
            if off < 14 || end <= off + 2 || end > size {
                return Err("a record outside its node".into());
            }
            let klen = be16(&node, off) as usize;
            let data = off + 2 + klen;
            if data > end {
                return Err("a key longer than its record".into());
            }
            f(&node[off..data], &node[data..end])?;
        }
        i = be32(&node, 0);
    }
    Ok(())
}

fn inflate(body: &[u8], out: &mut Vec<u8>) -> Result<(), String> {
    if body.first() == Some(&0xff) {
        out.extend_from_slice(&body[1..]);
        return Ok(());
    }
    flate2::read::ZlibDecoder::new(body).read_to_end(out).map_err(|e| format!("decmpfs: {e}"))?;
    Ok(())
}

/// The content of a decmpfs file: `attr` is its com.apple.decmpfs attribute, `rsrc` its resource fork.
pub fn decmpfs(attr: &[u8], rsrc: impl FnOnce() -> Result<Vec<u8>, String>) -> Result<Vec<u8>, String> {
    if attr.len() < 16 || &attr[..4] != b"fpmc" {
        return Err("a damaged com.apple.decmpfs attribute".into());
    }
    let kind = u32::from_le_bytes(attr[4..8].try_into().unwrap());
    let size = usize::try_from(u64::from_le_bytes(attr[8..16].try_into().unwrap())).map_err(|_| "decmpfs: size".to_string())?;
    if size > 1 << 30 {
        return Err(format!("decmpfs: a file of {size} bytes"));
    }
    let body = &attr[16..];
    let mut out = Vec::with_capacity(size + 1);
    match kind {
        3 => inflate(body, &mut out)?,
        4 => {
            let r = rsrc()?;
            let short = || "a short decmpfs resource fork".to_string();
            let le = |at: usize| -> Result<usize, String> {
                Ok(u32::from_le_bytes(r.get(at..at + 4).ok_or_else(short)?.try_into().unwrap()) as usize)
            };
            if r.len() < 4 {
                return Err(short());
            }
            let base = be32(&r, 0) as usize + 4;
            let count = le(base)?;
            for i in 0..count {
                let (o, n) = (le(base + 4 + 8 * i)?, le(base + 8 + 8 * i)?);
                inflate(r.get(base + o..base + o + n).ok_or_else(short)?, &mut out)?;
            }
        }
        other => return Err(format!("decmpfs type {other} is not read here")),
    }
    if out.len() < size {
        return Err(format!("decmpfs gave {} of {size} bytes", out.len()));
    }
    out.truncate(size);
    Ok(out)
}
