//! Property lists as Python's `plistlib` writes and reads them, byte for byte where the setup's files need it:
//! `dumps_binary` (FMT_BINARY, sort_keys=True), `dumps_xml` (FMT_XML, sort_keys=True) and `parse_binary` (bplist00).
//!
//! The writers follow plistlib's own: a binary file lists its objects in the order they are first met (a dictionary's keys, sorted,
//! then its values), a string, number, date or data that is met again is the same object (containers never are), the reference
//! and offset sizes are the smallest that fit, a string is ASCII or UTF-16BE, a float is always 8 bytes. The checks that make
//! this the same as Python are tests/plist-vectors (written by Python 3.12's plistlib), see the tests below.

use std::collections::HashMap;

#[derive(Clone, Debug, PartialEq)]
pub enum P {
    Dict(Vec<(String, P)>),
    Array(Vec<P>),
    Str(String),
    Int(i128),
    Real(f64),
    Bool(bool),
    Data(Vec<u8>),
    /// Seconds since 2001-01-01 (what the binary form stores; Python's naive datetime minus that date).
    Date(f64),
    /// plistlib's None (binary files only)
    Null,
    /// plistlib.UID (binary files only)
    Uid(u64),
}

impl P {
    pub fn s(v: &str) -> P {
        P::Str(v.to_string())
    }
    pub fn dict(items: Vec<(&str, P)>) -> P {
        P::Dict(items.into_iter().map(|(k, v)| (k.to_string(), v)).collect())
    }
    pub fn get(&self, key: &str) -> Option<&P> {
        match self {
            P::Dict(d) => d.iter().find(|(k, _)| k == key).map(|(_, v)| v),
            _ => None,
        }
    }
    /// `d[key] = value` of a Python dict: in place when the key is there, else at the end.
    pub fn set(&mut self, key: &str, value: P) {
        if let P::Dict(d) = self {
            match d.iter_mut().find(|(k, _)| k == key) {
                Some(slot) => slot.1 = value,
                None => d.push((key.to_string(), value)),
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------- binary writer

#[derive(PartialEq, Eq, Hash)]
enum Leaf {
    Str(String),
    Int(i128),
    Bool(bool),
    Real(u64),
    Date(u64),
    Data(Vec<u8>),
    Null,
}

enum Node {
    Leaf(P),
    Array(Vec<usize>),
    Dict(Vec<usize>, Vec<usize>),
}

struct Flat {
    list: Vec<Node>,
    leaves: HashMap<Leaf, usize>,
}

impl Flat {
    fn leaf(&mut self, key: Leaf, v: &P) -> usize {
        if let Some(&n) = self.leaves.get(&key) {
            return n;
        }
        let n = self.list.len();
        self.list.push(Node::Leaf(v.clone()));
        self.leaves.insert(key, n);
        n
    }

    /// `_flatten`: the reference number of @v, its parts numbered after it.
    fn flatten(&mut self, v: &P) -> usize {
        match v {
            P::Str(s) => self.leaf(Leaf::Str(s.clone()), v),
            P::Int(i) => self.leaf(Leaf::Int(*i), v),
            P::Bool(b) => self.leaf(Leaf::Bool(*b), v),
            P::Real(f) => self.leaf(Leaf::Real(f.to_bits()), v),
            P::Date(f) => self.leaf(Leaf::Date(f.to_bits()), v),
            P::Data(d) => self.leaf(Leaf::Data(d.clone()), v),
            P::Null => self.leaf(Leaf::Null, v),
            // (a UID is met by identity in plistlib: every one is its own object)
            P::Uid(_) => {
                let n = self.list.len();
                self.list.push(Node::Leaf(v.clone()));
                n
            }
            P::Array(a) => {
                let n = self.list.len();
                self.list.push(Node::Array(Vec::new()));
                let refs: Vec<usize> = a.iter().map(|x| self.flatten(x)).collect();
                self.list[n] = Node::Array(refs);
                n
            }
            P::Dict(d) => {
                let n = self.list.len();
                self.list.push(Node::Dict(Vec::new(), Vec::new()));
                let mut items: Vec<&(String, P)> = d.iter().collect();
                items.sort_by(|a, b| a.0.cmp(&b.0));
                // (the keys first, then the values, each in order)
                let keys: Vec<usize> = items.iter().map(|(k, _)| self.string_key(k)).collect();
                let vals: Vec<usize> = items.iter().map(|(_, x)| self.flatten(x)).collect();
                self.list[n] = Node::Dict(keys, vals);
                n
            }
        }
    }

    fn string_key(&mut self, k: &String) -> usize {
        self.leaf(Leaf::Str(k.clone()), &P::Str(k.clone()))
    }
}

fn count_to_size(n: u64) -> usize {
    if n < 1 << 8 {
        1
    } else if n < 1 << 16 {
        2
    } else if n < 1 << 32 {
        4
    } else {
        8
    }
}

fn put_uint(out: &mut Vec<u8>, v: u64, size: usize) {
    out.extend_from_slice(&v.to_be_bytes()[8 - size..]);
}

fn write_size(out: &mut Vec<u8>, token: u8, size: usize) {
    if size < 15 {
        out.push(token | size as u8);
    } else if size < 1 << 8 {
        out.extend_from_slice(&[token | 0xF, 0x10, size as u8]);
    } else if size < 1 << 16 {
        out.extend_from_slice(&[token | 0xF, 0x11]);
        out.extend_from_slice(&(size as u16).to_be_bytes());
    } else if size < 1 << 32 {
        out.extend_from_slice(&[token | 0xF, 0x12]);
        out.extend_from_slice(&(size as u32).to_be_bytes());
    } else {
        out.extend_from_slice(&[token | 0xF, 0x13]);
        out.extend_from_slice(&(size as u64).to_be_bytes());
    }
}

/// `plistlib.dumps(value, fmt=FMT_BINARY)` (sort_keys is its default, True).
pub fn dumps_binary(value: &P) -> Vec<u8> {
    let mut flat = Flat { list: Vec::new(), leaves: HashMap::new() };
    let top = flat.flatten(value);
    let n = flat.list.len();
    let ref_size = count_to_size(n as u64);
    let mut out = b"bplist00".to_vec();
    let mut offsets = vec![0u64; n];
    for (i, node) in flat.list.iter().enumerate() {
        offsets[i] = out.len() as u64;
        match node {
            Node::Leaf(v) => match v {
                P::Null => out.push(0x00),
                P::Uid(u) => {
                    if *u < 1 << 8 {
                        out.extend_from_slice(&[0x80, *u as u8]);
                    } else if *u < 1 << 16 {
                        out.push(0x81);
                        out.extend_from_slice(&(*u as u16).to_be_bytes());
                    } else if *u < 1 << 32 {
                        out.push(0x83);
                        out.extend_from_slice(&(*u as u32).to_be_bytes());
                    } else {
                        out.push(0x87);
                        out.extend_from_slice(&u.to_be_bytes());
                    }
                }
                P::Bool(false) => out.push(0x08),
                P::Bool(true) => out.push(0x09),
                P::Int(i) => {
                    let i = *i;
                    if i < 0 {
                        out.push(0x13);
                        out.extend_from_slice(&(i as i64).to_be_bytes());
                    } else if i < 1 << 8 {
                        out.extend_from_slice(&[0x10, i as u8]);
                    } else if i < 1 << 16 {
                        out.push(0x11);
                        out.extend_from_slice(&(i as u16).to_be_bytes());
                    } else if i < 1 << 32 {
                        out.push(0x12);
                        out.extend_from_slice(&(i as u32).to_be_bytes());
                    } else if i < 1 << 63 {
                        out.push(0x13);
                        out.extend_from_slice(&(i as u64).to_be_bytes());
                    } else {
                        out.push(0x14);
                        out.extend_from_slice(&i.to_be_bytes());
                    }
                }
                P::Real(f) => {
                    out.push(0x23);
                    out.extend_from_slice(&f.to_be_bytes());
                }
                P::Date(f) => {
                    out.push(0x33);
                    out.extend_from_slice(&f.to_be_bytes());
                }
                P::Data(d) => {
                    write_size(&mut out, 0x40, d.len());
                    out.extend_from_slice(d);
                }
                P::Str(s) => {
                    if s.is_ascii() {
                        write_size(&mut out, 0x50, s.len());
                        out.extend_from_slice(s.as_bytes());
                    } else {
                        let units: Vec<u16> = s.encode_utf16().collect();
                        write_size(&mut out, 0x60, units.len());
                        for u in units {
                            out.extend_from_slice(&u.to_be_bytes());
                        }
                    }
                }
                P::Array(_) | P::Dict(_) => unreachable!("containers are not leaves"),
            },
            Node::Array(refs) => {
                write_size(&mut out, 0xA0, refs.len());
                for r in refs {
                    put_uint(&mut out, *r as u64, ref_size);
                }
            }
            Node::Dict(keys, vals) => {
                write_size(&mut out, 0xD0, keys.len());
                for r in keys.iter().chain(vals.iter()) {
                    put_uint(&mut out, *r as u64, ref_size);
                }
            }
        }
    }
    let table_at = out.len() as u64;
    let offset_size = count_to_size(table_at);
    for o in &offsets {
        put_uint(&mut out, *o, offset_size);
    }
    out.extend_from_slice(&[0; 5]);
    out.push(0); // sort version
    out.push(offset_size as u8);
    out.push(ref_size as u8);
    out.extend_from_slice(&(n as u64).to_be_bytes());
    out.extend_from_slice(&(top as u64).to_be_bytes());
    out.extend_from_slice(&table_at.to_be_bytes());
    out
}

// ---------------------------------------------------------------------------------------------------- XML writer

fn escape(s: &str) -> Result<String, String> {
    let mut o = String::with_capacity(s.len());
    for c in s.chars() {
        match c {
            '&' => o.push_str("&amp;"),
            '<' => o.push_str("&lt;"),
            '>' => o.push_str("&gt;"),
            c if (c as u32) < 0x20 && c != '\t' && c != '\n' && c != '\r' => {
                return Err("strings can't contain control characters; use bytes instead".into());
            }
            c => o.push(c),
        }
    }
    Ok(o)
}

fn xml_value(out: &mut String, v: &P, level: usize) -> Result<(), String> {
    let ind = "\t".repeat(level);
    match v {
        P::Str(s) => out.push_str(&format!("{ind}<string>{}</string>\n", escape(s)?)),
        P::Bool(true) => out.push_str(&format!("{ind}<true/>\n")),
        P::Bool(false) => out.push_str(&format!("{ind}<false/>\n")),
        P::Int(i) => out.push_str(&format!("{ind}<integer>{i}</integer>\n")),
        P::Dict(d) => {
            if d.is_empty() {
                out.push_str(&format!("{ind}<dict/>\n"));
            } else {
                out.push_str(&format!("{ind}<dict>\n"));
                let mut items: Vec<&(String, P)> = d.iter().collect();
                items.sort_by(|a, b| a.0.cmp(&b.0));
                for (k, x) in items {
                    out.push_str(&format!("{}<key>{}</key>\n", "\t".repeat(level + 1), escape(k)?));
                    xml_value(out, x, level + 1)?;
                }
                out.push_str(&format!("{ind}</dict>\n"));
            }
        }
        P::Array(a) => {
            if a.is_empty() {
                out.push_str(&format!("{ind}<array/>\n"));
            } else {
                out.push_str(&format!("{ind}<array>\n"));
                for x in a {
                    xml_value(out, x, level + 1)?;
                }
                out.push_str(&format!("{ind}</array>\n"));
            }
        }
        P::Real(f) => out.push_str(&format!("{ind}<real>{}</real>\n", py_float_repr(*f))),
        P::Data(d) => {
            out.push_str(&format!("{ind}<data>\n"));
            // plistlib: lines of at most max(16, 76 - the indent counted with 8-column tabs) columns, one tab less than the element
            let width = (76usize.saturating_sub(8 * level)).max(16);
            let chunk = (width / 4) * 3;
            for part in d.chunks(chunk.max(3)) {
                out.push_str(&ind);
                out.push_str(&b64(part));
                out.push('\n');
            }
            out.push_str(&format!("{ind}</data>\n"));
        }
        P::Date(secs) => out.push_str(&format!("{ind}<date>{}</date>\n", date_text(*secs))),
        P::Null | P::Uid(_) => return Err("unsupported type for an XML plist".into()),
    }
    Ok(())
}

/// `plistlib.dumps(value, fmt=FMT_XML)` for dictionaries, arrays, strings, integers and booleans.
pub fn dumps_xml(value: &P) -> Result<Vec<u8>, String> {
    let mut out = String::from(
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n<plist version=\"1.0\">\n",
    );
    xml_value(&mut out, value, 0)?;
    out.push_str("</plist>\n");
    Ok(out.into_bytes())
}

// ---------------------------------------------------------------------------------------------------- binary reader

struct Reader<'a> {
    d: &'a [u8],
    offsets: Vec<u64>,
    ref_size: usize,
    depth: usize,
}

fn be(d: &[u8]) -> Option<u64> {
    if d.len() > 8 {
        return None;
    }
    Some(d.iter().fold(0u64, |a, b| a << 8 | *b as u64))
}

impl<'a> Reader<'a> {
    fn at(&self, off: u64, n: usize) -> Result<&'a [u8], String> {
        let off = off as usize;
        self.d.get(off..off.checked_add(n).ok_or("a size overflows")?).ok_or_else(|| "the plist ends inside an object".to_string())
    }

    /// The count of an object whose token ended in 0xF: an integer object follows.
    fn size(&self, low: u8, at: &mut u64) -> Result<usize, String> {
        if low != 0xF {
            return Ok(low as usize);
        }
        let tok = self.at(*at, 1)?[0];
        if tok >> 4 != 1 {
            return Err("a size is not an integer".into());
        }
        let n = 1usize << (tok & 0xF);
        let v = be(self.at(*at + 1, n)?).ok_or("a size is too long")?;
        *at += 1 + n as u64;
        Ok(v as usize)
    }

    fn object(&mut self, r: usize) -> Result<P, String> {
        self.depth += 1;
        if self.depth > 200 {
            return Err("the plist nests too deep".into());
        }
        let res = self.object_inner(r);
        self.depth -= 1;
        res
    }

    fn refs(&self, at: u64, n: usize) -> Result<Vec<usize>, String> {
        let raw = self.at(at, n.checked_mul(self.ref_size).ok_or("a count overflows")?)?;
        raw.chunks(self.ref_size).map(|c| be(c).map(|v| v as usize).ok_or_else(|| "a reference is too long".to_string())).collect()
    }

    fn object_inner(&mut self, r: usize) -> Result<P, String> {
        let off = *self.offsets.get(r).ok_or("a reference is outside the object table")?;
        let tok = self.at(off, 1)?[0];
        let (hi, lo) = (tok >> 4, tok & 0xF);
        let mut at = off + 1;
        match (hi, lo) {
            (0, 0) => Ok(P::Null),
            (8, l) => Ok(P::Uid(be(self.at(at, l as usize + 1)?).ok_or("a UID is too long")?)),
            (0, 8) => Ok(P::Bool(false)),
            (0, 9) => Ok(P::Bool(true)),
            (1, n) if n <= 4 => {
                let len = 1usize << n;
                let raw = self.at(at, len)?;
                if len == 16 {
                    let mut b = [0u8; 16];
                    b.copy_from_slice(raw);
                    Ok(P::Int(i128::from_be_bytes(b)))
                } else if n >= 3 {
                    Ok(P::Int(i64::from_be_bytes(raw.try_into().map_err(|_| "an integer is not 8 bytes")?) as i128))
                } else {
                    Ok(P::Int(be(raw).ok_or("an integer is too long")? as i128))
                }
            }
            (2, 2) => Ok(P::Real(f32::from_be_bytes(self.at(at, 4)?.try_into().unwrap()) as f64)),
            (2, 3) => Ok(P::Real(f64::from_be_bytes(self.at(at, 8)?.try_into().unwrap()))),
            (3, 3) => Ok(P::Date(f64::from_be_bytes(self.at(at, 8)?.try_into().unwrap()))),
            (4, l) => {
                let n = self.size(l, &mut at)?;
                Ok(P::Data(self.at(at, n)?.to_vec()))
            }
            (5, l) => {
                let n = self.size(l, &mut at)?;
                Ok(P::Str(String::from_utf8(self.at(at, n)?.to_vec()).map_err(|_| "an ASCII string is not ASCII")?))
            }
            (6, l) => {
                let n = self.size(l, &mut at)?;
                let raw = self.at(at, n.checked_mul(2).ok_or("a count overflows")?)?;
                let units: Vec<u16> = raw.chunks(2).map(|c| u16::from_be_bytes([c[0], c[1]])).collect();
                Ok(P::Str(String::from_utf16(&units).map_err(|_| "a UTF-16 string is not valid")?))
            }
            (0xA, l) => {
                let n = self.size(l, &mut at)?;
                let refs = self.refs(at, n)?;
                let mut a = Vec::with_capacity(n);
                for x in refs {
                    a.push(self.object(x)?);
                }
                Ok(P::Array(a))
            }
            (0xD, l) => {
                let n = self.size(l, &mut at)?;
                let keys = self.refs(at, n)?;
                let vals = self.refs(at + (n * self.ref_size) as u64, n)?;
                let mut d = Vec::with_capacity(n);
                for (k, v) in keys.into_iter().zip(vals) {
                    let key = match self.object(k)? {
                        P::Str(s) => s,
                        _ => return Err("a key is not a string".into()),
                    };
                    let val = self.object(v)?;
                    // (a Python dict: a key met again replaces the value and keeps its place)
                    match d.iter_mut().find(|(kk, _): &&mut (String, P)| *kk == key) {
                        Some(slot) => slot.1 = val,
                        None => d.push((key, val)),
                    }
                }
                Ok(P::Dict(d))
            }
            _ => Err(format!("a plist object of kind {tok:#04x} is not one this reader knows")),
        }
    }
}

/// `plistlib.loads(data)` for a binary plist.
pub fn parse_binary(d: &[u8]) -> Result<P, String> {
    if d.len() < 40 || &d[..6] != b"bplist" {
        return Err("not a binary plist".into());
    }
    let t = &d[d.len() - 32..];
    let (offset_size, ref_size) = (t[6] as usize, t[7] as usize);
    let num = be(&t[8..16]).ok_or("bad trailer")? as usize;
    let top = be(&t[16..24]).ok_or("bad trailer")? as usize;
    let table = be(&t[24..32]).ok_or("bad trailer")? as usize;
    if offset_size == 0 || offset_size > 8 || ref_size == 0 || ref_size > 8 {
        return Err("bad trailer".into());
    }
    let table_end = num.checked_mul(offset_size).and_then(|n| n.checked_add(table)).ok_or("bad trailer")?;
    if table_end > d.len() - 32 {
        return Err("the offset table is outside the file".into());
    }
    let offsets: Vec<u64> = d[table..table_end].chunks(offset_size).map(|c| be(c).unwrap_or(0)).collect();
    let mut r = Reader { d, offsets, ref_size, depth: 0 };
    r.object(top)
}

/// The top dictionary of a flat XML plist whose values are strings (SystemVersion.plist): `<key>K</key><string>V</string>` pairs.
pub fn parse_xml_strings(data: &[u8]) -> Option<P> {
    let text = String::from_utf8_lossy(data);
    if !text.contains("<plist") {
        return None;
    }
    let mut items = Vec::new();
    let mut rest: &str = &text;
    while let Some(k) = rest.find("<key>") {
        let after = &rest[k + 5..];
        let ke = after.find("</key>")?;
        let key = after[..ke].to_string();
        let tail = &after[ke + 6..];
        let t = tail.trim_start();
        if let Some(v) = t.strip_prefix("<string>") {
            let ve = v.find("</string>")?;
            items.push((key, P::Str(v[..ve].to_string())));
            rest = &v[ve..];
        } else {
            rest = tail;
        }
    }
    Some(P::Dict(items))
}

fn b64(data: &[u8]) -> String {
    use base64::Engine;
    base64::engine::general_purpose::STANDARD.encode(data)
}

/// Python's repr of a float, for the values a plist holds.
pub fn py_float_repr(f: f64) -> String {
    if f.is_nan() {
        return "nan".into();
    }
    if f.is_infinite() {
        return if f > 0.0 { "inf".into() } else { "-inf".into() };
    }
    if f == f.trunc() && f.abs() < 1e16 {
        return format!("{f:.1}");
    }
    let t = format!("{f:?}");
    match t.split_once('e') {
        Some((m, e)) => {
            let (sign, digits) = if let Some(d) = e.strip_prefix('-') { ('-', d) } else { ('+', e) };
            let digits = if digits.len() < 2 { format!("0{digits}") } else { digits.to_string() };
            format!("{m}e{sign}{digits}")
        }
        None => t,
    }
}

/// Days since 1970-01-01 to (year, month, day), proleptic Gregorian.
fn civil(days: i64) -> (i64, u32, u32) {
    let z = days + 719_468;
    let era = z.div_euclid(146_097);
    let doe = z.rem_euclid(146_097);
    let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146_096) / 365;
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = (doy - (153 * mp + 2) / 5 + 1) as u32;
    let m = if mp < 10 { mp + 3 } else { mp - 9 } as u32;
    (if m <= 2 { y + 1 } else { y }, m, d)
}

fn days_from_civil(y: i64, m: u32, d: u32) -> i64 {
    let y = if m <= 2 { y - 1 } else { y };
    let era = y.div_euclid(400);
    let yoe = y.rem_euclid(400);
    let mp = (if m > 2 { m - 3 } else { m + 9 }) as i64;
    let doy = (153 * mp + 2) / 5 + d as i64 - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146_097 + doe - 719_468
}

/// plistlib's `_date_to_string` of a date given as seconds since 2001-01-01 (microseconds are cut).
pub fn date_text(secs: f64) -> String {
    let whole = secs.floor() as i64;
    let unix = whole + 978_307_200;
    let (days, rem) = (unix.div_euclid(86_400), unix.rem_euclid(86_400));
    let (y, m, d) = civil(days);
    format!("{y:04}-{m:02}-{d:02}T{:02}:{:02}:{:02}Z", rem / 3600, rem % 3600 / 60, rem % 60)
}

fn date_from_text(t: &str) -> Option<f64> {
    // 2026-10-14T00:00:00Z
    let b = t.trim().as_bytes();
    if b.len() != 20 || b[4] != b'-' || b[7] != b'-' || b[10] != b'T' || b[13] != b':' || b[16] != b':' || b[19] != b'Z' {
        return None;
    }
    let n = |a: usize, z: usize| std::str::from_utf8(&b[a..z]).ok()?.parse::<i64>().ok();
    let (y, mo, d, h, mi, s) = (n(0, 4)?, n(5, 7)?, n(8, 10)?, n(11, 13)?, n(14, 16)?, n(17, 19)?);
    let unix = days_from_civil(y, mo as u32, d as u32) * 86_400 + h * 3600 + mi * 60 + s;
    Some((unix - 978_307_200) as f64)
}

// ---------------------------------------------------------------------------------------------------- XML reader

fn unescape(s: &str) -> Result<String, String> {
    if !s.contains('&') {
        return Ok(s.to_string());
    }
    let mut out = String::with_capacity(s.len());
    let mut rest = s;
    while let Some(at) = rest.find('&') {
        out.push_str(&rest[..at]);
        let end = rest[at..].find(';').ok_or("an entity has no end")? + at;
        let ent = &rest[at + 1..end];
        match ent {
            "amp" => out.push('&'),
            "lt" => out.push('<'),
            "gt" => out.push('>'),
            "quot" => out.push('"'),
            "apos" => out.push('\''),
            e if e.starts_with("#x") || e.starts_with("#X") => {
                out.push(char::from_u32(u32::from_str_radix(&e[2..], 16).map_err(|_| "a bad character reference")?).ok_or("a bad character reference")?)
            }
            e if e.starts_with('#') => out.push(char::from_u32(e[1..].parse().map_err(|_| "a bad character reference")?).ok_or("a bad character reference")?),
            e => return Err(format!("an unknown entity &{e};")),
        }
        rest = &rest[end + 1..];
    }
    out.push_str(rest);
    Ok(out)
}

#[derive(Debug)]
enum Tok {
    Open(String, bool),
    Close(String),
    Text(String),
}

fn tokens(text: &str) -> Result<Vec<Tok>, String> {
    let mut out = Vec::new();
    let mut i = 0;
    let b = text.as_bytes();
    while i < b.len() {
        if b[i] == b'<' {
            if text[i..].starts_with("<?") {
                i += text[i..].find("?>").ok_or("a processing instruction has no end")? + 2;
            } else if text[i..].starts_with("<!--") {
                i += text[i..].find("-->").ok_or("a comment has no end")? + 3;
            } else if text[i..].starts_with("<![CDATA[") {
                let e = text[i..].find("]]>").ok_or("a CDATA section has no end")?;
                out.push(Tok::Text(text[i + 9..i + e].to_string()));
                i += e + 3;
            } else if text[i..].starts_with("<!") {
                // the DOCTYPE (no internal subset in a plist)
                i += text[i..].find('>').ok_or("a declaration has no end")? + 1;
            } else {
                let e = text[i..].find('>').ok_or("a tag has no end")? + i;
                let inner = &text[i + 1..e];
                if let Some(name) = inner.strip_prefix('/') {
                    out.push(Tok::Close(name.trim().to_string()));
                } else {
                    let selfclose = inner.ends_with('/');
                    let inner = inner.trim_end_matches('/');
                    let name = inner.split_whitespace().next().unwrap_or("").to_string();
                    out.push(Tok::Open(name, selfclose));
                }
                i = e + 1;
            }
        } else {
            let e = text[i..].find('<').map(|x| x + i).unwrap_or(b.len());
            out.push(Tok::Text(unescape(&text[i..e])?));
            i = e;
        }
    }
    Ok(out)
}

struct XmlReader {
    toks: Vec<Tok>,
    at: usize,
}

impl XmlReader {
    fn skip_space(&mut self) {
        while let Some(Tok::Text(t)) = self.toks.get(self.at) {
            if t.trim().is_empty() {
                self.at += 1;
            } else {
                break;
            }
        }
    }

    /// The text up to the closing tag of @name (the element's own open tag was taken).
    fn text_until(&mut self, name: &str) -> Result<String, String> {
        let mut t = String::new();
        loop {
            match self.toks.get(self.at) {
                Some(Tok::Text(x)) => t.push_str(x),
                Some(Tok::Close(n)) if n == name => {
                    self.at += 1;
                    return Ok(t);
                }
                _ => return Err(format!("<{name}> is not closed")),
            }
            self.at += 1;
        }
    }

    fn value(&mut self) -> Result<P, String> {
        self.skip_space();
        let (name, selfclose) = match self.toks.get(self.at) {
            Some(Tok::Open(n, s)) => (n.clone(), *s),
            _ => return Err("a value was expected".into()),
        };
        self.at += 1;
        let v = match name.as_str() {
            "true" => P::Bool(true),
            "false" => P::Bool(false),
            "string" => P::Str(if selfclose { String::new() } else { self.text_until("string")? }),
            "integer" => {
                let t = self.text_until("integer")?;
                let t = t.trim();
                P::Int(if let Some(h) = t.strip_prefix("0x").or_else(|| t.strip_prefix("0X")) { i128::from_str_radix(h, 16).map_err(|_| "a bad integer")? } else { t.parse().map_err(|_| "a bad integer")? })
            }
            "real" => P::Real(self.text_until("real")?.trim().parse().map_err(|_| "a bad real")?),
            "data" => {
                use base64::Engine;
                let t: String = self.text_until("data")?.split_whitespace().collect();
                P::Data(base64::engine::general_purpose::STANDARD.decode(t).map_err(|_| "bad base64 data")?)
            }
            "date" => P::Date(date_from_text(&self.text_until("date")?).ok_or("a bad date")?),
            "array" => {
                let mut a = Vec::new();
                if !selfclose {
                    loop {
                        self.skip_space();
                        if let Some(Tok::Close(n)) = self.toks.get(self.at) {
                            if n == "array" {
                                self.at += 1;
                                break;
                            }
                        }
                        a.push(self.value()?);
                    }
                }
                P::Array(a)
            }
            "dict" => {
                let mut d: Vec<(String, P)> = Vec::new();
                if !selfclose {
                    loop {
                        self.skip_space();
                        match self.toks.get(self.at) {
                            Some(Tok::Close(n)) if n == "dict" => {
                                self.at += 1;
                                break;
                            }
                            Some(Tok::Open(n, false)) if n == "key" => {
                                self.at += 1;
                                let key = self.text_until("key")?;
                                let v = self.value()?;
                                match d.iter_mut().find(|(k, _)| *k == key) {
                                    Some(slot) => slot.1 = v,
                                    None => d.push((key, v)),
                                }
                            }
                            _ => return Err("a dict has something else than <key>".into()),
                        }
                    }
                }
                P::Dict(d)
            }
            other => return Err(format!("an unknown plist element <{other}>")),
        };
        Ok(v)
    }
}

/// `plistlib.loads` of an XML plist.
pub fn parse_xml(data: &[u8]) -> Result<P, String> {
    let text = std::str::from_utf8(data).map_err(|_| "an XML plist is not UTF-8")?;
    let mut r = XmlReader { toks: tokens(text)?, at: 0 };
    r.skip_space();
    match r.toks.get(r.at) {
        Some(Tok::Open(n, false)) if n == "plist" => r.at += 1,
        _ => return Err("not a plist".into()),
    }
    let v = r.value()?;
    r.skip_space();
    match r.toks.get(r.at) {
        Some(Tok::Close(n)) if n == "plist" => Ok(v),
        _ => Err("<plist> is not closed".into()),
    }
}

/// `plistlib.loads` of either form.
pub fn parse(data: &[u8]) -> Result<P, String> {
    if data.starts_with(b"bplist00") {
        parse_binary(data)
    } else {
        parse_xml(data)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn hex(b: &[u8]) -> String {
        b.iter().map(|x| format!("{x:02x}")).collect()
    }

    // Vectors from Python 3.12.5: plistlib.dumps(value, fmt=FMT_BINARY) / FMT_XML, printed as hex.
    #[test]
    fn binary_dictionary_with_a_shared_string_and_a_list() {
        let v = P::dict(vec![
            ("name", P::Array(vec![P::s("asoft")])),
            ("realname", P::Array(vec![P::s("asoft")])),
            ("uid", P::Array(vec![P::s("501")])),
            ("gid", P::Array(vec![P::s("20")])),
        ]);
        assert_eq!(
            hex(&dumps_binary(&v)),
            "62706c6973743030d4010203040507090a53676964546e616d65587265616c6e616d6553756964a106523230a1085561736f6674a108a10b533530310811151a2327292c2e3436380000000000000101000000000000000c0000000000000000000000000000003c"
        );
        assert_eq!(parse_binary(&dumps_binary(&v)).unwrap().get("realname"), Some(&P::Array(vec![P::s("asoft")])));
    }

    #[test]
    fn integers_take_the_smallest_size_and_negative_ones_eight_bytes() {
        let b = dumps_binary(&P::Array(vec![P::Int(5), P::Int(300), P::Int(70000), P::Int(5_000_000_000), P::Int(-1)]));
        assert_eq!(
            hex(&b),
            "62706c6973743030a50102030405100511012c120001117013000000012a05f20013ffffffffffffffff080e10131821000000000000010100000000000000060000000000000000000000000000002a"
        );
    }

    #[test]
    fn non_ascii_strings_are_utf16() {
        let b = dumps_binary(&P::s("a\u{e9}"));
        assert_eq!(hex(&b), "62706c697374303062006100e908000000000000010100000000000000010000000000000000000000000000000d");
        assert_eq!(parse_binary(&b).unwrap(), P::s("a\u{e9}"));
    }

    #[test]
    fn a_date_met_twice_is_one_object_and_the_other_leaf_kinds() {
        // {'a': d, 'b': [d, b'\x01\x02'], 'c': True, 'd': 2**40, 'e': 1.5} with d = 2026-10-12 00:00 (epoch 1791936000)
        let d = P::Date(1791936000.0 - 978307200.0);
        let v = P::dict(vec![
            ("a", d.clone()),
            ("b", P::Array(vec![d, P::Data(vec![1, 2])])),
            ("c", P::Bool(true)),
            ("d", P::Int(1 << 40)),
            ("e", P::Real(1.5)),
        ]);
        let b = dumps_binary(&v);
        assert_eq!(
            hex(&b),
            "62706c6973743030d501020304050607090a0b516151625163516451653341c83f7ec0000000a2060842010209130000010000000000233ff800000000000008131517191b1d26292c2d360000000000000101000000000000000c0000000000000000000000000000003f"
        );
        assert_eq!(parse_binary(&b).unwrap(), P::dict(vec![
            ("a", P::Date(1791936000.0 - 978307200.0)),
            ("b", P::Array(vec![P::Date(1791936000.0 - 978307200.0), P::Data(vec![1, 2])])),
            ("c", P::Bool(true)),
            ("d", P::Int(1 << 40)),
            ("e", P::Real(1.5)),
        ]));
    }

    #[test]
    fn a_flat_xml_plist_gives_its_strings() {
        let x = b"<?xml version=\"1.0\"?>\n<plist version=\"1.0\">\n<dict>\n\t<key>ProductBuildVersion</key>\n\t<string>24A446</string>\n\t<key>ProductVersion</key>\n\t<string>27.0.1</string>\n\t<key>X</key>\n\t<true/>\n</dict>\n</plist>\n";
        let p = parse_xml_strings(x).unwrap();
        assert_eq!(p.get("ProductVersion"), Some(&P::s("27.0.1")));
        assert_eq!(p.get("ProductBuildVersion"), Some(&P::s("24A446")));
        assert!(parse_xml_strings(b"nope").is_none());
    }

    #[test]
    fn xml_form_as_python_writes_it() {
        let v = P::dict(vec![
            ("Label", P::s("x")),
            ("RunAtLoad", P::Bool(true)),
            ("ProgramArguments", P::Array(vec![P::s("/bin/sh"), P::s("a && b 2>/dev/null")])),
            ("n", P::Int(501)),
            ("e", P::Array(vec![])),
            ("f", P::dict(vec![])),
        ]);
        let x = String::from_utf8(dumps_xml(&v).unwrap()).unwrap();
        assert_eq!(
            x,
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n<plist version=\"1.0\">\n<dict>\n\t<key>Label</key>\n\t<string>x</string>\n\t<key>ProgramArguments</key>\n\t<array>\n\t\t<string>/bin/sh</string>\n\t\t<string>a &amp;&amp; b 2&gt;/dev/null</string>\n\t</array>\n\t<key>RunAtLoad</key>\n\t<true/>\n\t<key>e</key>\n\t<array/>\n\t<key>f</key>\n\t<dict/>\n\t<key>n</key>\n\t<integer>501</integer>\n</dict>\n</plist>\n"
        );
    }
}
