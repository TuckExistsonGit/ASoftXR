//! resign7.py in Rust: iOS 7's arm64 code signed again with SHA-256 CodeDirectories (ad hoc), the way today's AMFI takes it,
//! and the byte patches of patches-11D257.json. Same bytes as the Python. A file is never held whole for this: its new content
//! is a source with byte patches over it and a tail (the signature), read in pieces and hashed as it is written.

use crate::ios7_hfs::{be32, Fork};
use crate::plist::{self, P};
use rayon::prelude::*;
use sha2::{Digest, Sha256};

const CPU_ARM64: u32 = 0x0100_000c;
const PAGE: usize = 4096;
/// Bytes read and written at once.
pub const PIECE: usize = 4 << 20;

/// Where a file's bytes come from.
pub enum Src {
    Mem(Vec<u8>),
    Fork(Fork),
    /// A slot file's filler (hfs2seed.py --slots): slot number and length.
    Slot(u32, u64),
    /// A file as it was before a set changed it (ios7_undo.rs)
    Over(Box<Content>),
}

impl Src {
    pub fn len(&self) -> u64 {
        match self {
            Src::Mem(v) => v.len() as u64,
            Src::Fork(f) => f.size,
            Src::Slot(_, n) => *n,
            Src::Over(c) => c.len(),
        }
    }

    pub fn read_at(&self, off: u64, buf: &mut [u8]) -> Result<(), String> {
        match self {
            Src::Over(c) => c.read_at(off, buf),
            Src::Mem(v) => {
                let s = usize::try_from(off).ok().and_then(|o| v.get(o..o + buf.len())).ok_or("a read past the end of a file")?;
                buf.copy_from_slice(s);
                Ok(())
            }
            Src::Fork(f) => f.read_at(off, buf),
            Src::Slot(i, n) => {
                if off + buf.len() as u64 > *n {
                    return Err("a read past the end of a slot".into());
                }
                let mut done = 0;
                while done < buf.len() {
                    let at = off + done as u64;
                    let mut page = [b'.'; PAGE];
                    let head = format!("asoft7 slot {} block {:>8} ", i, at / PAGE as u64);
                    page[..head.len()].copy_from_slice(head.as_bytes());
                    let from = (at % PAGE as u64) as usize;
                    let k = (PAGE - from).min(buf.len() - done);
                    buf[done..done + k].copy_from_slice(&page[from..from + k]);
                    done += k;
                }
                Ok(())
            }
        }
    }
}

/// A file as it goes into the set: `src[base .. base + keep]` with `patches` over it (offsets from base), then `tail`.
pub struct Content {
    pub src: Src,
    pub base: u64,
    pub keep: u64,
    pub patches: Vec<(u64, Vec<u8>)>,
    pub tail: Vec<u8>,
    /// Where the original's signature ends (an offset from base), once a plan has set `keep` to where it begins
    pub end: Option<u64>,
    /// XML of the entitlements a program gets on top of its own (`<key>..</key><value>`...); empty: none
    pub entitlements: String,
    /// Keys of its own entitlements it is signed without
    pub without: Vec<String>,
    /// The same for every program: taken away where it is there
    pub without_any: Vec<String>,
}

impl Content {
    pub fn plain(src: Src) -> Content {
        let keep = src.len();
        Content { src, base: 0, keep, patches: Vec::new(), tail: Vec::new(), end: None, entitlements: String::new(), without: Vec::new(), without_any: Vec::new() }
    }

    pub fn len(&self) -> u64 {
        self.keep + self.tail.len() as u64
    }

    /// Fills `buf` with the bytes at `off`; all of them must be in the file.
    pub fn read_at(&self, off: u64, buf: &mut [u8]) -> Result<(), String> {
        let end = off + buf.len() as u64;
        if end > self.len() {
            return Err("a read past the end of a file".into());
        }
        let body = self.keep.saturating_sub(off).min(buf.len() as u64) as usize;
        if body > 0 {
            self.src.read_at(self.base + off, &mut buf[..body])?;
            for (at, bytes) in &self.patches {
                let (a, b) = (off.max(*at), (off + body as u64).min(*at + bytes.len() as u64));
                if a < b {
                    buf[(a - off) as usize..(b - off) as usize].copy_from_slice(&bytes[(a - at) as usize..(b - at) as usize]);
                }
            }
        }
        if body < buf.len() {
            let t = (off + body as u64 - self.keep) as usize;
            let n = buf.len() - body;
            buf[body..].copy_from_slice(&self.tail[t..t + n]);
        }
        Ok(())
    }

    pub fn read(&self, off: u64, n: usize) -> Result<Vec<u8>, String> {
        let mut v = vec![0; n];
        self.read_at(off, &mut v)?;
        Ok(v)
    }
}

/// One run of patches-11D257.json.
#[derive(Debug)]
pub struct Run {
    pub at: u64,
    pub old: Old,
    pub new: Vec<Part>,
    pub why: String,
}

/// What a run expects the file to hold: the bytes themselves (the PC's table), or their length and SHA-256 (the app's kit,
/// which carries no bytes of Apple's).
#[derive(Debug)]
pub enum Old {
    Bytes(Vec<u8>),
    Sha256 { len: u64, hash: [u8; 32] },
}

impl Old {
    pub fn len(&self) -> u64 {
        match self {
            Old::Bytes(b) => b.len() as u64,
            Old::Sha256 { len, .. } => *len,
        }
    }
}

/// A piece of a run's new bytes: given, or taken from the run's own original bytes (from, length) so that the table does not
/// have to name them.
#[derive(Debug)]
pub enum Part {
    Bytes(Vec<u8>),
    Keep(u64, u64),
}

impl Run {
    fn new_len(&self) -> Option<u64> {
        self.new.iter().try_fold(0u64, |n, p| {
            n.checked_add(match p {
                Part::Bytes(b) => b.len() as u64,
                Part::Keep(from, len) => {
                    from.checked_add(*len).filter(|end| *end <= self.old.len())?;
                    *len
                }
            })
        })
    }

    /// The new bytes, with the kept pieces taken from @have (the run's original bytes).
    fn make(&self, have: &[u8]) -> Vec<u8> {
        let mut out = Vec::new();
        for p in &self.new {
            match p {
                Part::Bytes(b) => out.extend_from_slice(b),
                Part::Keep(from, len) => out.extend_from_slice(&have[*from as usize..(from + len) as usize]),
            }
        }
        out
    }
}

/// apply_patches: every original must be there (or, where the table gives bytes on both sides, the new ones already).
pub fn apply_patches(c: &mut Content, runs: &[Run]) -> Result<(), String> {
    for r in runs {
        let len = r.old.len();
        if r.new_len() != Some(len) || r.at.checked_add(len).is_none_or(|e| e > c.keep) {
            return Err(format!("patch at {:#x} ({}): outside the file or of two lengths", r.at, r.why));
        }
        let have = c.read(r.at, len as usize)?;
        let there = match &r.old {
            Old::Bytes(old) => have == *old,
            Old::Sha256 { hash, .. } => <[u8; 32]>::from(Sha256::digest(&have)) == *hash,
        };
        let new = if there {
            r.make(&have)
        } else {
            match (&r.old, r.new.as_slice()) {
                (Old::Bytes(_), [Part::Bytes(n)]) if have == *n => n.clone(),
                _ => return Err(format!("patch at {:#x} ({}): other bytes", r.at, r.why)),
            }
        };
        c.patches.push((r.at, new));
    }
    Ok(())
}

fn le32(d: &[u8], at: usize) -> Result<u32, String> {
    d.get(at..at + 4).map(|s| u32::from_le_bytes(s.try_into().unwrap())).ok_or_else(|| "a short Mach-O".into())
}
fn le64(d: &[u8], at: usize) -> Result<u64, String> {
    d.get(at..at + 8).map(|s| u64::from_le_bytes(s.try_into().unwrap())).ok_or_else(|| "a short Mach-O".into())
}

/// The arm64 slice of a 32-bit fat file: (offset, size).
fn fat_slice(c: &Content) -> Result<Option<(u64, u64)>, String> {
    if c.len() < 32 {
        return Ok(None);
    }
    let head = c.read(0, 8)?;
    if be32(&head, 0) != 0xcafe_babe {
        return Ok(None);
    }
    let n = be32(&head, 4) as u64;
    if n > 32 || 8 + 20 * n > c.len() {
        return Ok(None);
    }
    let table = c.read(8, 20 * n as usize)?;
    for e in table.chunks_exact(20) {
        if be32(e, 0) == CPU_ARM64 {
            let (off, size) = (be32(e, 8) as u64, be32(e, 12) as u64);
            if off.checked_add(size).is_none_or(|end| end > c.len()) {
                return Err("a fat file whose arm64 slice is cut short".into());
            }
            return Ok(Some((off, size)));
        }
    }
    Ok(None)
}

/// thin_arm64: a fat file becomes its arm64 slice; anything else stays.
pub fn thin(c: &mut Content) -> Result<(), String> {
    if let Some((off, size)) = fat_slice(c)? {
        assert!(c.patches.is_empty() && c.tail.is_empty());
        c.base += off;
        c.keep = size;
    }
    Ok(())
}

// ---------------------------------------------------------------------------------------- signature blobs

/// type -> blob of an embedded signature SuperBlob.
fn parse_superblob(blob: &[u8]) -> Result<Option<Vec<(u32, &[u8])>>, String> {
    if blob.len() < 12 || be32(blob, 0) != 0xfade_0cc0 {
        return Ok(None);
    }
    let count = be32(blob, 8) as usize;
    if count > 64 || 12 + 8 * count > blob.len() {
        return Err("a damaged code signature".into());
    }
    let mut out: Vec<(u32, &[u8])> = Vec::new();
    for i in 0..count {
        let (typ, off) = (be32(blob, 12 + 8 * i), be32(blob, 16 + 8 * i) as usize);
        if off + 8 > blob.len() {
            return Err("a damaged code signature".into());
        }
        let len = be32(blob, off + 4) as usize;
        let b = &blob[off..(off.saturating_add(len)).min(blob.len())];
        match out.iter_mut().find(|e| e.0 == typ) {
            Some(e) => e.1 = b,
            None => out.push((typ, b)),
        }
    }
    Ok(Some(out))
}

fn der(tag: u8, body: &[u8]) -> Vec<u8> {
    let n = body.len();
    let mut v = vec![tag];
    if n < 0x80 {
        v.push(n as u8);
    } else {
        let b = n.to_be_bytes();
        let skip = b.iter().take_while(|x| **x == 0).count();
        v.push(0x80 | (b.len() - skip) as u8);
        v.extend_from_slice(&b[skip..]);
    }
    v.extend_from_slice(body);
    v
}

fn der_value(v: &P) -> Option<Vec<u8>> {
    Some(match v {
        P::Bool(b) => der(0x01, &[if *b { 0xff } else { 0 }]),
        P::Int(n) => {
            // Python: max(1, (bit_length + 8) // 8) bytes, two's complement
            let bits = 128 - n.unsigned_abs().leading_zeros() as usize;
            let len = ((bits + 8) / 8).max(1);
            if len > 16 {
                return None;
            }
            der(0x02, &n.to_be_bytes()[16 - len..])
        }
        P::Str(s) => der(0x0c, s.as_bytes()),
        P::Array(a) => {
            let mut body = Vec::new();
            for x in a {
                body.extend(der_value(x)?);
            }
            der(0x30, &body)
        }
        P::Dict(d) => {
            let mut map = std::collections::BTreeMap::new();
            for (k, x) in d {
                map.insert(k.as_str(), x);
            }
            let mut body = Vec::new();
            for (k, x) in map {
                let mut e = der(0x0c, k.as_bytes());
                e.extend(der_value(x)?);
                body.extend(der(0x30, &e));
            }
            der(0xb0, &body)
        }
        P::Data(b) => der(0x04, b),
        _ => return None,
    })
}

/// The DER entitlements blob (CoreEntitlements) of an XML one; None where the Python raised (and left the blob out).
pub fn der_entitlements(xml_blob: &[u8]) -> Option<Vec<u8>> {
    let plist = plist::parse_xml(xml_blob.get(8..)?).ok()?;
    let mut inner = der(0x02, &[1]);
    inner.extend(der_value(&plist)?);
    let body = der(0x70, &inner);
    let mut out = 0xfade_7172u32.to_be_bytes().to_vec();
    out.extend((8 + body.len() as u32).to_be_bytes());
    out.extend(body);
    Some(out)
}

/// Whether an XML entitlements blob has a key.
pub fn has_key(xml_blob: &[u8], key: &str) -> bool {
    let k = format!("<key>{key}</key>");
    xml_blob.windows(k.len()).any(|w| w == k.as_bytes())
}

/// An XML entitlements blob without some of its keys; a key that is not there is an error, as in [with_entitlements].
pub fn without_entitlements(xml_blob: &[u8], keys: &[String]) -> Result<Vec<u8>, String> {
    let bad = |k: &str, e: &str| format!("entitlements: {k}: {e}");
    let mut text = std::str::from_utf8(xml_blob.get(8..).unwrap_or_default()).map_err(|_| bad("", "not text"))?.to_string();
    for k in keys {
        let name = format!("<key>{k}</key>");
        let at = text.find(&name).ok_or_else(|| bad(k, "not there"))?;
        let rest = &text[at + name.len()..];
        let open = rest.find('<').ok_or_else(|| bad(k, "no value"))?;
        let tag = &rest[open + 1..open + rest[open..].find('>').ok_or_else(|| bad(k, "no value"))?];
        let end = if tag.ends_with('/') {
            open + tag.len() + 2
        } else {
            let close = format!("</{tag}>");
            let e = rest.find(&close).ok_or_else(|| bad(k, "a value with no end"))?;
            if rest[open + 1..e].contains(&format!("<{tag}>")) {
                return Err(bad(k, "a value inside a value of its kind"));
            }
            e + close.len()
        };
        text.replace_range(at..at + name.len() + end, "");
    }
    if !matches!(plist::parse_xml(text.as_bytes()), Ok(P::Dict(_))) {
        return Err(bad("", "not a dictionary any more"));
    }
    let mut out = 0xfade_7171u32.to_be_bytes().to_vec();
    out.extend((8 + text.len() as u32).to_be_bytes());
    out.extend(text.as_bytes());
    Ok(out)
}

/// An XML entitlements blob with more keys in it. A key the program has already is an error: the table would be wrong about the program.
pub fn with_entitlements(xml_blob: Option<&[u8]>, more: &str) -> Result<Vec<u8>, String> {
    let bad = |e: &str| format!("entitlements: {e}");
    let own = match xml_blob {
        Some(b) => std::str::from_utf8(b.get(8..).unwrap_or_default()).map_err(|_| bad("not text"))?.to_string(),
        None => "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<plist version=\"1.0\"><dict/></plist>\n".to_string(),
    };
    let keys = |t: &str| match plist::parse_xml(t.as_bytes()) {
        Ok(P::Dict(d)) => Ok(d.into_iter().map(|(k, _)| k.to_string()).collect::<Vec<_>>()),
        _ => Err(bad("not a dictionary")),
    };
    let (had, new) = (keys(&own)?, keys(&format!("<plist version=\"1.0\"><dict>{more}</dict></plist>"))?);
    if let Some(k) = new.iter().find(|k| had.contains(k)) {
        return Err(bad(&format!("{k} is there already")));
    }
    let text = match (own.rfind("</dict>"), own.rfind("<dict/>")) {
        (Some(at), _) => format!("{}{more}{}", &own[..at], &own[at..]),
        (None, Some(at)) => format!("{}<dict>{more}</dict>{}", &own[..at], &own[at + 7..]),
        _ => return Err(bad("no dictionary")),
    };
    let mut out = 0xfade_7171u32.to_be_bytes().to_vec();
    out.extend((8 + text.len() as u32).to_be_bytes());
    out.extend(text.as_bytes());
    Ok(out)
}

/// Everything of the new signature but the page hashes.
pub struct Plan {
    identifier: Vec<u8>,
    flags: u32,
    /// (slot, blob), slots rising
    blobs: Vec<(u32, Vec<u8>)>,
    exec_base: u64,
    exec_limit: u64,
    exec_flags: u64,
    code: u64,
    /// The signature's room after the code, padding included.
    size: u64,
}

impl Plan {
    fn new(old: &[(u32, &[u8])], code: u64, exec: (u64, u64, u64), cache: bool) -> Result<Plan, String> {
        let get = |t: u32| old.iter().find(|e| e.0 == t).map(|e| e.1);
        let cd = get(0).ok_or("a signature with no CodeDirectory")?;
        if cd.len() < 24 {
            return Err("a short CodeDirectory".into());
        }
        let flags = be32(cd, 12);
        let at = be32(cd, 20) as usize;
        let rest = cd.get(at..).ok_or("a CodeDirectory with no identifier")?;
        let end = rest.iter().position(|b| *b == 0).ok_or("a CodeDirectory with no identifier")?;
        let identifier = rest[..end].to_vec();
        let mut blobs = Vec::new();
        if let Some(b) = get(2) {
            blobs.push((2, b.to_vec()));
        }
        if let Some(b) = get(5) {
            blobs.push((5, b.to_vec()));
            if let Some(d) = der_entitlements(b) {
                blobs.push((7, d));
            }
        }
        let mut p = Plan { identifier, flags: flags | 0x2, blobs, exec_base: exec.0, exec_limit: exec.1, exec_flags: exec.2, code, size: 0 };
        let pages = code.div_ceil(PAGE as u64) as usize;
        let len = p.superblob(&vec![[0u8; 32]; pages]).0.len() as u64;
        // a Mach-O's signature is padded to 16 bytes; the dyld cache ends on 16 KiB
        p.size = if cache { len + (16384 - (code + len) % 16384) % 16384 } else { (len + 15) & !15 };
        Ok(p)
    }

    /// (the SuperBlob, the cdhash)
    fn superblob(&self, pages: &[[u8; 32]]) -> (Vec<u8>, [u8; 20]) {
        let nspecial = self.blobs.iter().map(|b| b.0).max().unwrap_or(0);
        let ident_off = 88u32;
        let hash_off = ident_off + self.identifier.len() as u32 + 1 + 32 * nspecial;
        let length = hash_off + 32 * pages.len() as u32;
        let mut cd = Vec::with_capacity(length as usize);
        let big = self.code >= 1 << 32;
        for v in [0xfade_0c02, length, 0x20400, self.flags, hash_off, ident_off, nspecial, pages.len() as u32, if big { 0 } else { self.code as u32 }] {
            cd.extend(v.to_be_bytes());
        }
        cd.extend([32u8, 2, 0, 12]);
        cd.extend([0u8; 16]);
        for v in [if big { self.code } else { 0 }, self.exec_base, self.exec_limit, self.exec_flags] {
            cd.extend(v.to_be_bytes());
        }
        cd.extend(&self.identifier);
        cd.push(0);
        for slot in (1..=nspecial).rev() {
            match self.blobs.iter().find(|b| b.0 == slot) {
                Some(b) => cd.extend(Sha256::digest(&b.1).as_slice()),
                None => cd.extend([0u8; 32]),
            }
        }
        for h in pages {
            cd.extend(h);
        }
        let cdhash: [u8; 20] = Sha256::digest(&cd)[..20].try_into().unwrap();
        let mut entries: Vec<(u32, &[u8])> = vec![(0, &cd)];
        entries.extend(self.blobs.iter().map(|b| (b.0, b.1.as_slice())));
        let head = 12 + 8 * entries.len();
        let total = head + entries.iter().map(|e| e.1.len()).sum::<usize>();
        let mut sb = Vec::with_capacity(total);
        for v in [0xfade_0cc0, total as u32, entries.len() as u32] {
            sb.extend(v.to_be_bytes());
        }
        let mut at = head as u32;
        for (typ, b) in &entries {
            sb.extend(typ.to_be_bytes());
            sb.extend(at.to_be_bytes());
            at += b.len() as u32;
        }
        for (_, b) in &entries {
            sb.extend(*b);
        }
        (sb, cdhash)
    }

    /// The length the signed file will have.
    pub fn len(&self) -> u64 {
        self.code + self.size
    }
}

/// resign_cache up to the hashing: None when it is not a signed dyld cache (the content stays as it is).
pub fn plan_cache(c: &mut Content) -> Result<Option<Plan>, String> {
    if c.len() < 0x30 || c.read(0, 7)? != b"dyld_v1" {
        return Ok(None);
    }
    let off = le64(&c.read(0x28, 8)?, 0)?;
    if off == 0 || off >= c.len() {
        return Ok(None);
    }
    if c.len() - off > 64 << 20 {
        return Err("a dyld cache signature of an unlikely size".into());
    }
    let blob = c.read(off, (c.len() - off) as usize)?;
    let Some(old) = parse_superblob(&blob)? else { return Ok(None) };
    if !old.iter().any(|e| e.0 == 0) {
        return Ok(None);
    }
    let plan = Plan::new(&old, off, (0, 0, 0), true)?;
    c.end = Some(c.keep);
    c.keep = off;
    Ok(Some(plan))
}

/// resign_macho up to the hashing: a thin arm64 Mach-O (or a fat file's arm64 slice) with a signature has its load commands
/// set for the new one. None: not a signed arm64 Mach-O, the content stays as it is (fat files too).
pub fn plan_macho(c: &mut Content) -> Result<Option<Plan>, String> {
    if c.len() < 32 {
        return Ok(None);
    }
    let head = c.read(0, 8)?;
    let slice = if be32(&head, 0) == 0xcafe_babe {
        match fat_slice(c)? {
            Some(s) => s,
            None => return Ok(None),
        }
    } else if le32(&head, 0)? == 0xfeed_facf && le32(&head, 4)? == CPU_ARM64 {
        (0, c.keep)
    } else {
        return Ok(None);
    };
    let (base, size) = slice;
    if size < 32 {
        return Ok(None);
    }
    let h = c.read(base, 32)?;
    let (ftype, ncmds, cmds) = (le32(&h, 12)?, le32(&h, 16)?, le32(&h, 20)? as u64);
    if le32(&h, 0)? != 0xfeed_facf || 32 + cmds > size || cmds > 16 << 20 {
        return Ok(None);
    }
    let lc = c.read(base, 32 + cmds as usize)?;
    let (mut at, mut sig, mut linkedit, mut text) = (32usize, None, None, None);
    for _ in 0..ncmds {
        let (cmd, n) = (le32(&lc, at)?, le32(&lc, at + 4)? as usize);
        if cmd == 0x1d {
            sig = Some(at);
        } else if cmd == 0x19 {
            let name = lc.get(at + 8..at + 24).ok_or("a short segment command")?;
            let name = &name[..name.iter().rposition(|b| *b != 0).map_or(0, |i| i + 1)];
            if name == b"__LINKEDIT" {
                linkedit = Some(at);
            } else if name == b"__TEXT" {
                text = Some(at);
            }
        }
        if n < 8 {
            return Err("a damaged load command".into());
        }
        at += n;
    }
    let (Some(sig), Some(linkedit)) = (sig, linkedit) else { return Ok(None) };
    let (dataoff, datasize) = (le32(&lc, sig + 8)? as u64, le32(&lc, sig + 12)? as u64);
    if dataoff + datasize > size || datasize > 64 << 20 || dataoff < 32 + cmds {
        return Ok(None);
    }
    let blob = c.read(base + dataoff, datasize as usize)?;
    let Some(mut old) = parse_superblob(&blob)? else { return Ok(None) };
    if !old.iter().any(|e| e.0 == 0) {
        return Ok(None);
    }
    let more;
    let own = old.iter().find(|e| e.0 == 5).map(|e| e.1);
    let mut without = c.without.clone();
    without.extend(c.without_any.iter().filter(|k| !c.without.contains(k) && own.is_some_and(|o| has_key(o, k))).cloned());
    if !c.entitlements.is_empty() || !without.is_empty() {
        let less = if without.is_empty() { None } else { Some(without_entitlements(own.ok_or("no entitlements to take a key from")?, &without)?) };
        more = with_entitlements(less.as_deref().or(own), &c.entitlements)?;
        old.retain(|e| e.0 != 5);
        old.push((5, &more));
    }
    let (exec_base, exec_limit) = match text {
        Some(t) => (le64(&lc, t + 40)?, le64(&lc, t + 48)?),
        None => (0, 0),
    };
    let plan = Plan::new(&old, dataoff, (exec_base, exec_limit, u64::from(ftype == 2)), false)?;
    let vmsize = le64(&lc, linkedit + 32)?;
    let fileoff = le64(&lc, linkedit + 40)?;
    let filesize = (dataoff + plan.size).checked_sub(fileoff).ok_or("__LINKEDIT after its own signature")?;
    let vmsize = vmsize.max((filesize + 0x3fff) & !0x3fff);
    // patches are offsets from the slice's start, as the content's are once it is the slice
    let shift = |p: &[(u64, Vec<u8>)]| -> Vec<(u64, Vec<u8>)> {
        p.iter()
            .filter_map(|(at, b)| {
                let skip = base.saturating_sub(*at);
                (skip < b.len() as u64).then(|| (at + skip - base, b[skip as usize..].to_vec()))
            })
            .collect()
    };
    c.patches = shift(&c.patches);
    c.base += base;
    c.keep = dataoff;
    c.end = Some(dataoff + datasize);
    let mut cmd = (dataoff as u32).to_le_bytes().to_vec();
    cmd.extend((plan.size as u32).to_le_bytes());
    c.patches.push((sig as u64 + 8, cmd));
    let mut seg = vmsize.to_le_bytes().to_vec();
    seg.extend(fileoff.to_le_bytes());
    seg.extend(filesize.to_le_bytes());
    c.patches.push((linkedit as u64 + 32, seg));
    Ok(Some(plan))
}

/// Hands every piece of the file to `out` in order, hashing the pages as they pass; with a plan the signature is the tail.
/// The cdhash of a signed file. A piece is at most [PIECE] bytes; all but the last one of the file are whole pages.
pub fn emit(c: &mut Content, plan: Option<&Plan>, mut out: impl FnMut(&[u8]) -> Result<(), String>) -> Result<Option<[u8; 20]>, String> {
    let mut buf = vec![0u8; PIECE.min(c.len().max(plan.map_or(0, Plan::len)) as usize)];
    let Some(plan) = plan else {
        let mut off = 0;
        while off < c.len() {
            let n = (c.len() - off).min(buf.len() as u64) as usize;
            c.read_at(off, &mut buf[..n])?;
            out(&buf[..n])?;
            off += n as u64;
        }
        return Ok(None);
    };
    debug_assert_eq!(plan.code, c.keep);
    c.tail.clear();
    let mut pages: Vec<[u8; 32]> = Vec::with_capacity(plan.code.div_ceil(PAGE as u64) as usize);
    // the code's whole pieces go out as they are hashed; its last one waits for the signature, so that every write but the
    // file's last is of whole blocks
    let mut off = 0;
    let mut rest: Vec<u8> = Vec::new();
    while off < plan.code {
        let n = (plan.code - off).min(PIECE as u64) as usize;
        c.read_at(off, &mut buf[..n])?;
        pages.par_extend(buf[..n].par_chunks(PAGE).map(|p| <[u8; 32]>::from(Sha256::digest(p))));
        off += n as u64;
        if off < plan.code {
            out(&buf[..n])?;
        } else {
            rest = buf[..n].to_vec();
        }
    }
    let (sb, cdhash) = plan.superblob(&pages);
    if sb.len() as u64 > plan.size {
        return Err("the signature is larger than planned".into());
    }
    let mut tail = sb;
    tail.resize(plan.size as usize, 0);
    rest.extend_from_slice(&tail);
    for piece in rest.chunks(PIECE) {
        out(piece)?;
    }
    c.tail = tail;
    Ok(Some(cdhash))
}
