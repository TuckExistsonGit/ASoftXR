//! userland/roottweak/config.py, launchd.py and macho.py in Rust: the device, the daemon policy and the preference seeds the kit's
//! config folder holds (TOML), launchd's job set (plist dictionaries), and a signed Mach-O's CDHash.

use crate::plist::P;
use crate::rt_tree::R;
use oneios_common::pyjson::Value;
use sha2::{Digest, Sha256, Sha384};
use std::collections::{BTreeMap, BTreeSet};
use std::path::Path;

// ---------------------------------------------------------------------------------------------------- TOML to values

/// A TOML value as a JSON value (Python's tomllib dict, then json.dump).
pub fn tv(v: &toml::Value) -> Value {
    match v {
        toml::Value::String(s) => Value::str(s),
        toml::Value::Integer(i) => Value::Int(*i as i128),
        toml::Value::Float(f) => Value::Float(*f),
        toml::Value::Boolean(b) => Value::Bool(*b),
        toml::Value::Datetime(d) => Value::str(d.to_string()),
        toml::Value::Array(a) => Value::List(a.iter().map(tv).collect()),
        toml::Value::Table(t) => Value::Dict(t.iter().map(|(k, v)| (k.clone(), tv(v))).collect()),
    }
}

/// A TOML value as a plist value (a preference's value).
pub fn tp(v: &toml::Value) -> P {
    match v {
        toml::Value::String(s) => P::Str(s.clone()),
        toml::Value::Integer(i) => P::Int(*i as i128),
        toml::Value::Float(f) => P::Real(*f),
        toml::Value::Boolean(b) => P::Bool(*b),
        toml::Value::Datetime(d) => P::Str(d.to_string()),
        toml::Value::Array(a) => P::Array(a.iter().map(tp).collect()),
        toml::Value::Table(t) => P::Dict(t.iter().map(|(k, v)| (k.clone(), tp(v))).collect()),
    }
}

fn load(dir: &Path, name: &str) -> R<toml::Table> {
    let text = std::fs::read_to_string(dir.join(name)).map_err(|e| format!("{}: {e}", dir.join(name).display()))?;
    text.parse::<toml::Table>().map_err(|e| format!("{name}: {e}"))
}

// ---------------------------------------------------------------------------------------------------- the device

pub struct Device {
    /// device, display, adt, mobilegestalt as JSON values (the tables' own order)
    pub tables: Vec<(String, Value)>,
}

impl Device {
    pub fn table(&self, name: &str) -> &Value {
        self.tables.iter().find(|(k, _)| k == name).map(|(_, v)| v).expect("a table of the device profile")
    }
    pub fn str_of(&self, table: &str, key: &str) -> String {
        self.table(table).get(key).and_then(Value::as_str).unwrap_or("").to_string()
    }
    pub fn int_of(&self, table: &str, key: &str) -> i128 {
        self.table(table).get(key).and_then(Value::as_int).unwrap_or(0)
    }
}

pub const SCALES: [i64; 2] = [2, 3];

/// The device profile. `scale` (2 or 3) replaces the profile's UI scale in every place that states it.
pub fn device(dir: &Path, name: &str, scale: Option<i64>) -> R<Device> {
    let mut d = load(dir, name)?;
    for t in ["device", "display", "adt", "mobilegestalt"] {
        if !d.contains_key(t) {
            return Err(format!("{name}: no [{t}]"));
        }
    }
    let class = d["device"].get("device_class").and_then(|v| v.as_str()).unwrap_or("").to_string();
    if class != "iPhone" {
        return Err(format!("{name}: OneiOS targets iOS on an iPhone, not {class}"));
    }
    if let Some(s) = scale {
        if !SCALES.contains(&s) {
            return Err(format!("the UI scale is 2 or 3, not {s}"));
        }
        d.get_mut("display").unwrap().as_table_mut().unwrap().insert("scale".into(), toml::Value::Integer(s));
    }
    let disp = d["display"].as_table().unwrap().clone();
    let sc = disp["scale"].as_integer().unwrap();
    let (w, h) = (disp["width"].as_integer().unwrap(), disp["height"].as_integer().unwrap());
    {
        let display = d.get_mut("display").unwrap().as_table_mut().unwrap();
        display.insert("points".into(), toml::Value::Array(vec![toml::Value::Integer(w.div_euclid(sc)), toml::Value::Integer(h.div_euclid(sc))]));
    }
    {
        let adt = d.get_mut("adt").unwrap().as_table_mut().unwrap();
        adt.get_mut("chosen").and_then(|c| c.as_table_mut()).ok_or("adt.chosen is missing")?.insert("display-scale".into(), toml::Value::Integer(sc));
        let product = adt.entry("product").or_insert_with(|| toml::Value::Table(toml::Table::new()));
        product.as_table_mut().ok_or("adt.product is not a table")?.insert("artwork-scale-factor".into(), toml::Value::Integer(sc));
    }
    {
        let mg = d.get_mut("mobilegestalt").unwrap().as_table_mut().unwrap();
        let expect = mg.entry("expect").or_insert_with(|| toml::Value::Table(toml::Table::new())).as_table_mut().ok_or("mobilegestalt.expect is not a table")?;
        expect.insert("main-screen-scale".into(), toml::Value::String(sc.to_string()));
        expect.insert("main-screen-width".into(), toml::Value::String(w.to_string()));
        expect.insert("main-screen-height".into(), toml::Value::String(h.to_string()));
    }
    let mut tables = Vec::new();
    for t in ["device", "display", "adt", "mobilegestalt"] {
        tables.push((t.to_string(), tv(&d[t])));
    }
    Ok(Device { tables })
}

// ---------------------------------------------------------------------------------------------------- the daemon policy

pub struct Group {
    pub labels: Vec<String>,
    pub source: String,
    pub default: bool,
}

pub struct Daemons {
    pub keep: BTreeSet<String>,
    pub keep_reasons: BTreeMap<String, String>,
    pub idle: BTreeMap<String, String>,
    /// label -> why, in the file's order
    pub replace: Vec<(String, String)>,
    pub replace_default: bool,
    pub groups: Vec<(String, Group)>,
}

fn strs(v: Option<&toml::Value>) -> Vec<String> {
    v.and_then(|v| v.as_array()).map(|a| a.iter().filter_map(|x| x.as_str().map(String::from)).collect()).unwrap_or_default()
}

pub fn daemons(dir: &Path) -> R<Daemons> {
    let raw = load(dir, "daemons.toml")?;
    let keep_t = raw.get("keep").and_then(|v| v.as_table()).ok_or("daemons.toml: no [keep]")?;
    let keep: BTreeSet<String> = strs(keep_t.get("labels")).into_iter().collect();
    let keep_reasons: BTreeMap<String, String> =
        keep_t.get("reasons").and_then(|v| v.as_table()).map(|t| t.iter().filter_map(|(k, v)| v.as_str().map(|s| (k.clone(), s.to_string()))).collect()).unwrap_or_default();
    let idle: BTreeMap<String, String> =
        raw.get("idle").and_then(|v| v.as_table()).map(|t| t.iter().filter_map(|(k, v)| v.as_str().map(|s| (k.clone(), s.to_string()))).collect()).unwrap_or_default();
    let rep = raw.get("replace").and_then(|v| v.as_table()).ok_or("daemons.toml: no [replace]")?;
    let replace: Vec<(String, String)> =
        rep.get("labels").and_then(|v| v.as_table()).ok_or("daemons.toml: no [replace.labels]")?.iter().map(|(k, v)| (k.clone(), v.as_str().unwrap_or("").to_string())).collect();
    let replace_default = rep.get("default").and_then(|v| v.as_bool()).unwrap_or(true);
    let mut groups = Vec::new();
    if let Some(g) = raw.get("group").and_then(|v| v.as_table()) {
        for (name, body) in g {
            let b = body.as_table().ok_or("daemons.toml: a group is not a table")?;
            groups.push((
                name.clone(),
                Group { labels: strs(b.get("labels")), source: b.get("source").and_then(|v| v.as_str()).unwrap_or("").to_string(), default: b.get("default").and_then(|v| v.as_bool()).unwrap_or(false) },
            ));
        }
    }
    let d = Daemons { keep, keep_reasons, idle, replace, replace_default, groups };
    d.check()?;
    Ok(d)
}

impl Daemons {
    /// The policy must not contradict itself: nothing kept or idled is also disabled.
    fn check(&self) -> R<()> {
        let mut problems: Vec<String> = Vec::new();
        let mut seen: BTreeMap<String, String> = BTreeMap::new();
        for (name, g) in &self.groups {
            if g.source.is_empty() {
                problems.push(format!("group {name} names no source"));
            }
            for label in &g.labels {
                if let Some(prev) = seen.get(label) {
                    problems.push(format!("{label} is in groups {prev} and {name}"));
                }
                seen.insert(label.clone(), name.clone());
            }
        }
        for (label, _) in &self.replace {
            if let Some(prev) = seen.get(label) {
                problems.push(format!("{label} is replaced and in group {prev}"));
            }
            seen.insert(label.clone(), "replace".to_string());
        }
        for (label, where_) in &seen {
            if self.keep.contains(label) {
                problems.push(format!("{label} is kept and in {where_}"));
            }
            if self.idle.contains_key(label) {
                problems.push(format!("{label} is idled and in {where_}"));
            }
        }
        if problems.is_empty() {
            Ok(())
        } else {
            Err(format!("daemons.toml: {}", problems.join("; ")))
        }
    }

    /// {label: why} to disable: the default groups and `groups`, less `without` groups and `keep` labels.
    pub fn selected(&self, groups: &[String], without: &[String], keep: &[String]) -> R<BTreeMap<String, String>> {
        for name in groups.iter().chain(without.iter()) {
            if name != "replace" && !self.groups.iter().any(|(g, _)| g == name) {
                let mut names: Vec<&str> = self.groups.iter().map(|(g, _)| g.as_str()).collect();
                names.sort_unstable();
                return Err(format!("no daemon group {name}; there are: replace, {}", names.join(", ")));
            }
        }
        let mut out = BTreeMap::new();
        if (self.replace_default || groups.iter().any(|g| g == "replace")) && !without.iter().any(|g| g == "replace") {
            for (label, _) in &self.replace {
                out.insert(label.clone(), "replace".to_string());
            }
        }
        for (name, g) in &self.groups {
            if (g.default || groups.iter().any(|x| x == name)) && !without.iter().any(|x| x == name) {
                for label in &g.labels {
                    out.insert(label.clone(), name.clone());
                }
            }
        }
        for label in keep {
            out.remove(label);
        }
        Ok(out)
    }
}

pub struct Pref {
    pub user: String,
    pub domain: String,
    pub group: String,
    pub values: Vec<(String, toml::Value)>,
}

pub fn prefs(dir: &Path) -> R<Vec<Pref>> {
    let raw = load(dir, "prefs.toml")?;
    let list = raw.get("pref").and_then(|v| v.as_array()).ok_or("prefs.toml: no [[pref]]")?;
    let mut out = Vec::new();
    for p in list {
        let t = p.as_table().ok_or("prefs.toml: a pref is not a table")?;
        let user = t.get("user").and_then(|v| v.as_str()).unwrap_or("").to_string();
        let domain = t.get("domain").and_then(|v| v.as_str()).unwrap_or("").to_string();
        let group = t.get("group").and_then(|v| v.as_str()).unwrap_or("").to_string();
        let source = t.get("source").and_then(|v| v.as_str()).unwrap_or("");
        if !["mobile", "root", "any"].contains(&user.as_str()) || domain.is_empty() || group.is_empty() || source.is_empty() {
            return Err(format!("prefs.toml: {domain}: needs user, domain, group and source"));
        }
        let values = t.get("values").and_then(|v| v.as_table()).map(|vt| vt.iter().map(|(k, v)| (k.clone(), v.clone())).collect()).unwrap_or_default();
        out.push(Pref { user, domain, group, values });
    }
    Ok(out)
}

// ---------------------------------------------------------------------------------------------------- launchd's job set

pub const CACHE: &str = "System/Library/xpc/launchd.plist";
pub const DAEMONS_DIR: &str = "System/Library/LaunchDaemons";
pub const OVERRIDES_DIR: &str = "db/com.apple.xpc.launchd";

/// {label: (group, key, job)} of every job in a compiled cache dictionary (the first one met for a label).
pub fn jobs(cache: &P) -> BTreeMap<String, (String, String)> {
    let mut out = BTreeMap::new();
    if let P::Dict(groups) = cache {
        for (group, entries) in groups {
            let P::Dict(entries) = entries else { continue };
            for (key, job) in entries {
                if let P::Dict(_) = job {
                    if let Some(P::Str(label)) = job.get("Label") {
                        out.entry(label.clone()).or_insert_with(|| (group.clone(), key.clone()));
                    }
                }
            }
        }
    }
    out
}

/// The `Override` dictionaries of a jetsam properties plist.
fn override_tables(jetsam: &P) -> Vec<&P> {
    let mut out = Vec::new();
    if let P::Dict(versions) = jetsam {
        for (_, body) in versions {
            if !matches!(body, P::Dict(_)) {
                continue;
            }
            for kind in ["Daemon", "XPCService"] {
                if let Some(k) = body.get(kind) {
                    if let Some(t @ P::Dict(_)) = k.get("Override") {
                        out.push(t);
                    }
                }
            }
        }
    }
    out
}

/// Labels a jetsam properties plist marks `DisableAllowed = false`.
pub fn forced(jetsam: &P) -> BTreeSet<String> {
    let mut out = BTreeSet::new();
    for t in override_tables(jetsam) {
        if let P::Dict(entries) = t {
            for (label, entry) in entries {
                if let Some(P::Bool(false)) = entry.get("DisableAllowed") {
                    out.insert(label.clone());
                }
            }
        }
    }
    out
}

/// The disabled.plist content: `existing` with `disable` set.
pub fn overrides(existing: &P, disable: &[String]) -> P {
    let mut out = match existing {
        P::Dict(d) => P::Dict(d.clone()),
        _ => P::Dict(Vec::new()),
    };
    for label in disable {
        out.set(label, P::Bool(true));
    }
    out
}

// ---------------------------------------------------------------------------------------------------- a signed Mach-O

#[derive(Clone, Debug)]
pub struct Slice {
    pub arch: String,
    pub cdhash: String,
    pub hash: String,
    pub identifier: String,
    pub adhoc: bool,
    pub page_size: u64,
    pub platform: Option<String>,
}

pub fn is_macho(d: &[u8]) -> bool {
    if d.len() < 4 {
        return false;
    }
    let le = u32::from_le_bytes([d[0], d[1], d[2], d[3]]);
    let be = u32::from_be_bytes([d[0], d[1], d[2], d[3]]);
    le == 0xFEEDFACF || be == 0xCAFEBABE || be == 0xCAFEBABF
}

fn be32(d: &[u8], at: usize) -> Option<u32> {
    Some(u32::from_be_bytes(d.get(at..at + 4)?.try_into().ok()?))
}
fn le32(d: &[u8], at: usize) -> Option<u32> {
    Some(u32::from_le_bytes(d.get(at..at + 4)?.try_into().ok()?))
}

fn sha1(data: &[u8]) -> [u8; 20] {
    let mut h: [u32; 5] = [0x67452301, 0xEFCDAB89, 0x98BADCFE, 0x10325476, 0xC3D2E1F0];
    let mut msg = data.to_vec();
    msg.push(0x80);
    while msg.len() % 64 != 56 {
        msg.push(0);
    }
    msg.extend_from_slice(&((data.len() as u64) * 8).to_be_bytes());
    for chunk in msg.chunks(64) {
        let mut w = [0u32; 80];
        for i in 0..16 {
            w[i] = u32::from_be_bytes([chunk[4 * i], chunk[4 * i + 1], chunk[4 * i + 2], chunk[4 * i + 3]]);
        }
        for i in 16..80 {
            w[i] = (w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16]).rotate_left(1);
        }
        let (mut a, mut b, mut c, mut d, mut e) = (h[0], h[1], h[2], h[3], h[4]);
        for (i, wi) in w.iter().enumerate() {
            let (f, k) = match i {
                0..=19 => ((b & c) | (!b & d), 0x5A827999),
                20..=39 => (b ^ c ^ d, 0x6ED9EBA1),
                40..=59 => ((b & c) | (b & d) | (c & d), 0x8F1BBCDC),
                _ => (b ^ c ^ d, 0xCA62C1D6),
            };
            let t = a.rotate_left(5).wrapping_add(f).wrapping_add(e).wrapping_add(k).wrapping_add(*wi);
            e = d;
            d = c;
            c = b.rotate_left(30);
            b = a;
            a = t;
        }
        h[0] = h[0].wrapping_add(a);
        h[1] = h[1].wrapping_add(b);
        h[2] = h[2].wrapping_add(c);
        h[3] = h[3].wrapping_add(d);
        h[4] = h[4].wrapping_add(e);
    }
    let mut out = [0u8; 20];
    for (i, x) in h.iter().enumerate() {
        out[4 * i..4 * i + 4].copy_from_slice(&x.to_be_bytes());
    }
    out
}

fn slices(data: &[u8]) -> Result<Vec<(usize, usize)>, String> {
    if data.len() < 8 {
        return Err("too short for a Mach-O".into());
    }
    let magic = be32(data, 0).unwrap();
    if magic == 0xCAFEBABE || magic == 0xCAFEBABF {
        let count = be32(data, 4).unwrap() as usize;
        if count > 16 {
            return Err("not a fat Mach-O".into());
        }
        let mut out = Vec::new();
        for i in 0..count {
            if magic == 0xCAFEBABE {
                let at = 8 + 20 * i;
                out.push((be32(data, at + 8).ok_or("a fat header is cut")? as usize, be32(data, at + 12).ok_or("a fat header is cut")? as usize));
            } else {
                let at = 8 + 32 * i;
                let off = u64::from_be_bytes(data.get(at + 8..at + 16).ok_or("a fat header is cut")?.try_into().unwrap()) as usize;
                let size = u64::from_be_bytes(data.get(at + 16..at + 24).ok_or("a fat header is cut")?.try_into().unwrap()) as usize;
                out.push((off, size));
            }
        }
        return Ok(out);
    }
    Ok(vec![(0, data.len())])
}

fn code_directories(blob: &[u8]) -> Result<Vec<Vec<u8>>, String> {
    if blob.len() < 12 {
        return Err("signature too short".into());
    }
    let (magic, length, count) = (be32(blob, 0).unwrap(), be32(blob, 4).unwrap() as usize, be32(blob, 8).unwrap() as usize);
    if magic != 0xFADE0CC0 || length > blob.len() {
        return Err("no embedded signature".into());
    }
    let mut out = Vec::new();
    for i in 0..count {
        let offset = be32(blob, 12 + 8 * i + 4).ok_or("signature index out of range")? as usize;
        if offset + 8 > length {
            return Err("signature index out of range".into());
        }
        let (bm, bl) = (be32(blob, offset).unwrap(), be32(blob, offset + 4).unwrap() as usize);
        if bm == 0xFADE0C02 {
            if offset + bl > length || bl < 44 {
                return Err("code directory out of range".into());
            }
            out.push(blob[offset..offset + bl].to_vec());
        }
    }
    Ok(out)
}

fn describe_slice(data: &[u8]) -> Result<Slice, String> {
    if data.len() < 32 {
        return Err("too short for a Mach-O".into());
    }
    let magic = le32(data, 0).unwrap();
    if magic != 0xFEEDFACF {
        return Err("not a 64-bit little-endian Mach-O".into());
    }
    let (cputype, cpusubtype, ncmds, sizeofcmds) = (le32(data, 4).unwrap(), le32(data, 8).unwrap(), le32(data, 16).unwrap() as usize, le32(data, 20).unwrap() as usize);
    let arch = if cputype == 0x0100000C {
        if cpusubtype & 0x00FFFFFF == 2 { "arm64e".to_string() } else { "arm64".to_string() }
    } else {
        format!("cpu-{cputype:#x}")
    };
    let mut platform: Option<String> = None;
    let mut signature: Option<&[u8]> = None;
    let mut at = 32usize;
    for _ in 0..ncmds {
        if at + 8 > data.len().min(32 + sizeofcmds) {
            return Err("load commands out of range".into());
        }
        let (cmd, size) = (le32(data, at).unwrap(), le32(data, at + 4).unwrap() as usize);
        if size < 8 {
            return Err("bad load command".into());
        }
        if cmd == 0x1D {
            let (offset, length) = (le32(data, at + 8).ok_or("bad load command")? as usize, le32(data, at + 12).ok_or("bad load command")? as usize);
            if offset + length > data.len() {
                return Err("signature out of range".into());
            }
            signature = Some(&data[offset..offset + length]);
        } else if cmd == 0x32 {
            let p = le32(data, at + 8).ok_or("bad load command")?;
            platform = Some(match p {
                1 => "macos".to_string(),
                2 => "ios".to_string(),
                3 => "tvos".to_string(),
                4 => "watchos".to_string(),
                6 => "maccatalyst".to_string(),
                7 => "iossimulator".to_string(),
                _ => p.to_string(),
            });
        }
        at += size;
    }
    let signature = signature.ok_or("not signed (no LC_CODE_SIGNATURE)")?;
    let mut best: Option<(u32, Slice)> = None;
    for dir in code_directories(signature)? {
        let flags = be32(&dir, 12).unwrap();
        let ident_offset = be32(&dir, 20).unwrap() as usize;
        let (hash_type, page_shift) = (dir[37], dir[39]);
        let (name, rank) = match hash_type {
            1 => ("sha1", 1),
            3 => ("sha256", 2),
            2 => ("sha256", 3),
            4 => ("sha384", 4),
            _ => continue,
        };
        if best.as_ref().map_or(true, |b| rank > b.0) {
            let digest: Vec<u8> = match name {
                "sha1" => sha1(&dir).to_vec(),
                "sha256" => Sha256::digest(&dir).to_vec(),
                _ => Sha384::digest(&dir).to_vec(),
            };
            let end = dir[ident_offset.min(dir.len())..].iter().position(|b| *b == 0).map(|p| p + ident_offset);
            let identifier = match end {
                Some(e) if e > 0 => String::from_utf8_lossy(&dir[ident_offset..e]).into_owned(),
                _ => String::new(),
            };
            best = Some((
                rank,
                Slice {
                    arch: arch.clone(),
                    cdhash: crate::kernel::hex_of(&digest[..20]),
                    hash: name.to_string(),
                    identifier,
                    adhoc: flags & 0x2 != 0,
                    page_size: if page_shift != 0 { 1u64 << page_shift } else { 0 },
                    platform: platform.clone(),
                },
            ));
        }
    }
    best.map(|b| b.1).ok_or_else(|| "signature has no usable code directory".to_string())
}

/// One record per architecture of a signed Mach-O file.
pub fn describe(data: &[u8]) -> Result<Vec<Slice>, String> {
    let mut out = Vec::new();
    for (offset, size) in slices(data)? {
        let end = (offset + size).min(data.len());
        out.push(describe_slice(data.get(offset..end).ok_or("a slice is outside the file")?)?);
    }
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sha1_of_abc() {
        assert_eq!(crate::kernel::hex_of(&sha1(b"abc")), "a9993e364706816aba3e25717850c26c9cd0d89d");
        assert_eq!(crate::kernel::hex_of(&sha1(b"")), "da39a3ee5e6b4b0d3255bfef95601890afd80709");
        let long = vec![b'a'; 1000];
        assert_eq!(crate::kernel::hex_of(&sha1(&long)), "291e9a6c66994949b57ba5e650361e98fc36b1ba");
    }

    #[test]
    fn dates_and_macho_magic() {
        assert!(is_macho(&[0xcf, 0xfa, 0xed, 0xfe]));
        assert!(is_macho(&[0xca, 0xfe, 0xba, 0xbe]));
        assert!(!is_macho(b"#!/b"));
        assert!(!is_macho(b"ab"));
    }
}
