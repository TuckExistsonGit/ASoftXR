//! SET/os.img.undo: what the setup keeps of Apple's root volume beside os.img, so that a later kit can be applied to a finished set
//! with neither the IPSW nor its key (`ios7-update`). os.img already holds nearly all of the original bytes; this file holds the rest:
//! every entry of the volume with its owner, attributes and place in os.img, and for each file that was changed the bytes that the
//! patches and the new signature took the place of. It is made on the phone from the user's own IPSW and stays there.
//!
//!   "asoft ios7 undo 1\n", a zlib stream (the body below), the SHA-256 of both. The body, little endian, strings and byte runs
//!   behind a u32 length: os.img's size and SHA-256, the entries of data.seed, the paths left out by the trim rules (sorted), the
//!   CDHashes of the code in data.seed, the entries in the order of the walk.

use crate::ios7_apfs::{BS, S_IFLNK, S_IFMT, S_IFREG};
use crate::ios7_hfs::Fork;
use crate::ios7_sign::{Content, Src};
use sha2::{Digest, Sha256};
use std::fs::{self, File};
use std::io::{Read, Write};
use std::path::Path;
use std::sync::Arc;

pub const NAME: &str = "os.img.undo";
const MAGIC: &[u8] = b"asoft ios7 undo 1\n";
/// More than any real one unpacks to.
const MOST: u64 = 512 << 20;

/// What a changed file had where it is another one now: runs over its kept part, and what followed that (Apple's signature).
#[derive(Default, Debug, PartialEq, Clone)]
pub struct Back {
    pub keep: u64,
    pub runs: Vec<(u64, Vec<u8>)>,
    pub tail: Vec<u8>,
}

/// An entry of the root volume, everything but what is below /private/var.
#[derive(Default, Debug, PartialEq, Clone)]
pub struct Item {
    pub path: String,
    pub mode: u16,
    pub uid: u32,
    pub gid: u32,
    pub xattrs: Vec<(String, Vec<u8>)>,
    /// a link's
    pub target: String,
    /// a file's place in os.img
    pub start: u64,
    pub size: u64,
    /// a hard link in the original: the trim rules do not ask for it
    pub hard: bool,
    pub back: Option<Back>,
}

#[derive(Default, Debug, PartialEq)]
pub struct Undo {
    pub os_size: u64,
    pub os_sha256: [u8; 32],
    pub seed_entries: u64,
    pub trimmed: Vec<String>,
    pub seed_code: Vec<([u8; 20], String)>,
    pub items: Vec<Item>,
}

/// The original bytes a planned file is about to lose; None when it goes out as it is.
pub fn back(c: &Content) -> Result<Option<Back>, String> {
    let end = c.end.unwrap_or(c.keep);
    if c.patches.is_empty() && end == c.keep {
        return Ok(None);
    }
    let read = |from: u64, to: u64| -> Result<Vec<u8>, String> {
        let mut v = vec![0; (to - from) as usize];
        c.src.read_at(c.base + from, &mut v)?;
        Ok(v)
    };
    let mut spans: Vec<(u64, u64)> = c.patches.iter().map(|(at, b)| (*at, (at + b.len() as u64).min(c.keep))).filter(|s| s.0 < s.1).collect();
    spans.sort_unstable();
    let mut joined: Vec<(u64, u64)> = Vec::new();
    for s in spans {
        match joined.last_mut() {
            Some(l) if s.0 <= l.1 => l.1 = l.1.max(s.1),
            _ => joined.push(s),
        }
    }
    let runs = joined.into_iter().map(|(a, b)| Ok((a, read(a, b)?))).collect::<Result<_, String>>()?;
    Ok(Some(Back { keep: c.keep, runs, tail: read(c.keep, end)? }))
}

impl Item {
    /// The file's original content, read out of the os.img it was put into.
    pub fn source(&self, os: &Arc<File>) -> Result<Src, String> {
        let fork = Src::Fork(Fork { file: os.clone(), runs: vec![(self.start * BS as u64, self.size)], size: self.size });
        let Some(b) = &self.back else { return Ok(fork) };
        if b.keep > self.size {
            return Err(format!("/{}: the undo file does not fit it", self.path));
        }
        let mut c = Content::plain(fork);
        c.keep = b.keep;
        c.patches = b.runs.clone();
        c.tail = b.tail.clone();
        Ok(Src::Over(Box::new(c)))
    }
}

// --------------------------------------------------------------------------------------------------- the file

fn put(v: &mut Vec<u8>, b: &[u8]) {
    v.extend((b.len() as u32).to_le_bytes());
    v.extend(b);
}

struct Cur<'a>(&'a [u8]);

impl<'a> Cur<'a> {
    fn take(&mut self, n: usize) -> Result<&'a [u8], String> {
        if n > self.0.len() {
            return Err("it is cut short".into());
        }
        let (a, b) = self.0.split_at(n);
        self.0 = b;
        Ok(a)
    }
    fn u16(&mut self) -> Result<u16, String> {
        Ok(u16::from_le_bytes(self.take(2)?.try_into().unwrap()))
    }
    fn u32(&mut self) -> Result<u32, String> {
        Ok(u32::from_le_bytes(self.take(4)?.try_into().unwrap()))
    }
    fn u64(&mut self) -> Result<u64, String> {
        Ok(u64::from_le_bytes(self.take(8)?.try_into().unwrap()))
    }
    fn bytes(&mut self) -> Result<Vec<u8>, String> {
        let n = self.u32()? as usize;
        Ok(self.take(n)?.to_vec())
    }
    fn text(&mut self) -> Result<String, String> {
        String::from_utf8(self.bytes()?).map_err(|_| "a name that is not UTF-8".into())
    }
}

impl Undo {
    fn body(&self) -> Vec<u8> {
        let mut v = Vec::new();
        v.extend(self.os_size.to_le_bytes());
        v.extend(self.os_sha256);
        v.extend(self.seed_entries.to_le_bytes());
        v.extend((self.trimmed.len() as u32).to_le_bytes());
        for t in &self.trimmed {
            put(&mut v, t.as_bytes());
        }
        v.extend((self.seed_code.len() as u32).to_le_bytes());
        for (h, p) in &self.seed_code {
            v.extend(h);
            put(&mut v, p.as_bytes());
        }
        v.extend((self.items.len() as u32).to_le_bytes());
        for i in &self.items {
            put(&mut v, i.path.as_bytes());
            v.extend(i.mode.to_le_bytes());
            v.extend(i.uid.to_le_bytes());
            v.extend(i.gid.to_le_bytes());
            v.extend((i.xattrs.len() as u32).to_le_bytes());
            for (n, x) in &i.xattrs {
                put(&mut v, n.as_bytes());
                put(&mut v, x);
            }
            match i.mode & S_IFMT {
                S_IFLNK => put(&mut v, i.target.as_bytes()),
                S_IFREG => {
                    v.extend(i.start.to_le_bytes());
                    v.extend(i.size.to_le_bytes());
                    v.push(u8::from(i.back.is_some()) | u8::from(i.hard) << 1);
                    if let Some(b) = &i.back {
                        v.extend(b.keep.to_le_bytes());
                        v.extend((b.runs.len() as u32).to_le_bytes());
                        for (at, r) in &b.runs {
                            v.extend(at.to_le_bytes());
                            put(&mut v, r);
                        }
                        put(&mut v, &b.tail);
                    }
                }
                _ => {}
            }
        }
        v
    }

    fn parse(body: &[u8]) -> Result<Undo, String> {
        let mut c = Cur(body);
        let mut u = Undo { os_size: c.u64()?, os_sha256: c.take(32)?.try_into().unwrap(), seed_entries: c.u64()?, ..Undo::default() };
        for _ in 0..c.u32()? {
            u.trimmed.push(c.text()?);
        }
        for _ in 0..c.u32()? {
            u.seed_code.push((c.take(20)?.try_into().unwrap(), c.text()?));
        }
        for _ in 0..c.u32()? {
            let mut i = Item { path: c.text()?, mode: c.u16()?, uid: c.u32()?, gid: c.u32()?, ..Item::default() };
            for _ in 0..c.u32()? {
                i.xattrs.push((c.text()?, c.bytes()?));
            }
            match i.mode & S_IFMT {
                S_IFLNK => i.target = c.text()?,
                S_IFREG => {
                    (i.start, i.size) = (c.u64()?, c.u64()?);
                    let bits = c.take(1)?[0];
                    i.hard = bits & 2 != 0;
                    if bits & 1 != 0 {
                        let mut b = Back { keep: c.u64()?, ..Back::default() };
                        for _ in 0..c.u32()? {
                            b.runs.push((c.u64()?, c.bytes()?));
                        }
                        b.tail = c.bytes()?;
                        i.back = Some(b);
                    }
                }
                _ => {}
            }
            u.items.push(i);
        }
        if c.0.is_empty() { Ok(u) } else { Err("it has bytes after its end".into()) }
    }

    pub fn write(&self, path: &Path) -> Result<(), String> {
        let err = |e: std::io::Error| format!("{}: {e}", path.display());
        let mut z = flate2::write::ZlibEncoder::new(MAGIC.to_vec(), flate2::Compression::default());
        z.write_all(&self.body()).map_err(err)?;
        let mut all = z.finish().map_err(err)?;
        let sum = Sha256::digest(&all);
        all.extend(sum);
        let mut f = File::create(path).map_err(err)?;
        f.write_all(&all).map_err(err)?;
        f.sync_all().map_err(err)
    }

    pub fn read(path: &Path) -> Result<Undo, String> {
        let err = |e: String| format!("{}: {e}", path.display());
        let all = fs::read(path).map_err(|e| err(e.to_string()))?;
        if all.len() < MAGIC.len() + 32 || !all.starts_with(MAGIC) {
            return Err(err("not an undo file this version reads".into()));
        }
        let (data, sum) = all.split_at(all.len() - 32);
        if Sha256::digest(data).as_slice() != sum {
            return Err(err("damaged".into()));
        }
        let mut body = Vec::new();
        flate2::read::ZlibDecoder::new(&data[MAGIC.len()..]).take(MOST).read_to_end(&mut body).map_err(|e| err(e.to_string()))?;
        Undo::parse(&body).map_err(err)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn what_a_file_loses_comes_back() {
        let original: Vec<u8> = (0..200).collect();
        let mut c = Content::plain(Src::Mem(original.clone()));
        // the slice 20..180 of a fat file; its last 40 bytes are the signature; runs that touch, overlap and pass the kept part's end
        (c.base, c.keep, c.end) = (20, 120, Some(160));
        c.patches = vec![(50, vec![0xff; 10]), (4, vec![0xff; 4]), (55, vec![0xfe; 10]), (118, vec![0xfd; 8])];
        let b = back(&c).unwrap().unwrap();
        assert_eq!(b.runs.iter().map(|r| (r.0, r.1.len())).collect::<Vec<_>>(), [(4, 4), (50, 15), (118, 2)]);
        let mut now = c.read(0, 120).unwrap();
        now.extend([0xee; 70]);
        let dir = std::env::temp_dir().join(format!("asoft-undo-{}", std::process::id()));
        let mut img = vec![0u8; 3 * BS];
        img.extend(&now);
        fs::write(&dir, img).unwrap();
        let item = Item { path: "a".into(), mode: S_IFREG, start: 3, size: now.len() as u64, back: Some(b), ..Item::default() };
        let src = item.source(&Arc::new(File::open(&dir).unwrap())).unwrap();
        let mut got = vec![0; src.len() as usize];
        src.read_at(0, &mut got).unwrap();
        assert_eq!(got, original[20..180]);
        assert_eq!(back(&Content::plain(Src::Mem(original))).unwrap(), None);
        fs::remove_file(dir).unwrap();
    }

    #[test]
    fn a_damaged_or_cut_file_is_refused() {
        let path = std::env::temp_dir().join(format!("asoft-undo-file-{}", std::process::id()));
        let u = Undo {
            os_size: 9,
            seed_entries: 3,
            trimmed: vec!["x/y".into()],
            seed_code: vec![([7; 20], "private/var/z".into())],
            items: vec![
                Item { path: "l".into(), mode: S_IFLNK | 0o755, target: "../é".into(), xattrs: vec![("n".into(), vec![1])], ..Item::default() },
                Item { path: "f".into(), mode: S_IFREG | 0o644, start: 61, size: 5, hard: true, back: Some(Back { keep: 4, runs: vec![(1, vec![2])], tail: vec![3] }), ..Item::default() },
            ],
            ..Undo::default()
        };
        u.write(&path).unwrap();
        assert_eq!(Undo::read(&path).unwrap(), u);
        let good = fs::read(&path).unwrap();
        let mut bad = good.clone();
        bad[MAGIC.len() + 9] ^= 1;
        for b in [&bad[..], &good[..good.len() - 1], &good[..10], &[][..]] {
            fs::write(&path, b).unwrap();
            assert!(Undo::read(&path).is_err());
        }
        fs::remove_file(path).unwrap();
    }
}
