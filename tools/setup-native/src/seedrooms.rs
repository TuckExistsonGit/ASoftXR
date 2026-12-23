//! visionOS's synthetic rooms and its one feature flag, added to the Data seed: the port of the PC's rn-seed.py. The rooms are
//! Apple's files (of the visionOS Simulator Runtime; fetched on the phone, never carried), the flag is our own small plist. The
//! seed `seed-pack` made keeps its members byte for byte; the new members go behind its last one, written as Python's tarfile
//! writes them (pax), so that the whole file is the one the PC made. A seed with another hash makes the guest erase its Data
//! store, so "byte for byte" is the point.
//!
//! The order is rn-seed.py's: every folder first (the rooms' tree as os.walk visits it, then the extra tree's), then every file in
//! the same order. The folders the seed has already are not written again.

use std::collections::HashSet;
use std::fs::{self, File};
use std::io::{Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};

/// Where RealityEnvironment finds the rooms when the kernel points XCODE_BUILT_PRODUCTS at .../asoft (patch 0175, asoft-rooms=1).
pub const ROOMS_BASE: &str = "MobileAsset/PreinstalledAssetsV2/InstallWithOs/com_apple_MobileAsset_SystemEnvironmentAsset/asoft/System/Library/Assets/SystemEnvironments/SyntheticEnvironments";
/// The folders the OS volume's own /private/var has already.
const THERE: [&str; 4] = ["MobileAsset", "MobileAsset/PreinstalledAssetsV2", "MobileAsset/PreinstalledAssetsV2/InstallWithOs", "preferences"];
const BLOCK: usize = 512;
const TAIL: u64 = 65536;

/// Folders (their names in the seed) and files (name, source) of one tree under @prefix, in os.walk's order with sorted names.
fn walk(top: &Path, prefix: &str, dirs: &mut Vec<String>, seen: &mut HashSet<String>, files: &mut Vec<(String, PathBuf)>) -> Result<(), String> {
    fn add_dir(name: &str, dirs: &mut Vec<String>, seen: &mut HashSet<String>) {
        let parts: Vec<&str> = name.split('/').collect();
        for k in 1..=parts.len() {
            let d = parts[..k].join("/");
            if seen.insert(d.clone()) {
                dirs.push(d);
            }
        }
    }
    fn one(dir: &Path, name: &str, dirs: &mut Vec<String>, seen: &mut HashSet<String>, files: &mut Vec<(String, PathBuf)>) -> Result<(), String> {
        if !name.is_empty() {
            add_dir(name, dirs, seen);
        }
        let mut subs = Vec::new();
        let mut own = Vec::new();
        for e in fs::read_dir(dir).map_err(|e| format!("{}: {e}", dir.display()))? {
            let e = e.map_err(|e| e.to_string())?;
            let n = e.file_name().into_string().map_err(|_| format!("{}: a name that is not text", dir.display()))?;
            let t = e.file_type().map_err(|e| e.to_string())?;
            if t.is_dir() {
                subs.push(n);
            } else if t.is_file() {
                own.push(n);
            } else {
                return Err(format!("{}/{n}: not a plain file or folder", dir.display()));
            }
        }
        subs.sort();
        own.sort();
        let join = |n: &str| if name.is_empty() { n.to_string() } else { format!("{name}/{n}") };
        for n in own {
            files.push((join(&n), dir.join(&n)));
        }
        for n in subs {
            one(&dir.join(&n), &join(&n), dirs, seen, files)?;
        }
        Ok(())
    }
    one(top, prefix, dirs, seen, files)
}

/// @value in an octal field of @width bytes: width - 1 digits and a NUL.
fn octal(field: &mut [u8], value: u64) {
    let w = field.len() - 1;
    let s = format!("{value:0w$o}");
    field[..w].copy_from_slice(&s.as_bytes()[s.len() - w..]);
    field[w] = 0;
}

fn ustar(name: &str, mode: u64, size: u64, mtime: u64, kind: u8) -> [u8; BLOCK] {
    let mut h = [0u8; BLOCK];
    let n = name.as_bytes();
    let k = n.len().min(100);
    h[..k].copy_from_slice(&n[..k]);
    octal(&mut h[100..108], mode);
    octal(&mut h[108..116], 0);
    octal(&mut h[116..124], 0);
    octal(&mut h[124..136], size);
    octal(&mut h[136..148], mtime);
    h[148..156].fill(b' ');
    h[156] = kind;
    h[257..265].copy_from_slice(b"ustar\x0000");
    let sum: u64 = h.iter().map(|b| *b as u64).sum();
    let s = format!("{sum:06o}\0");
    h[148..155].copy_from_slice(s.as_bytes());
    h
}

fn pad(out: &mut Vec<u8>) {
    let n = out.len().next_multiple_of(BLOCK);
    out.resize(n, 0);
}

/// The headers of one member, with the pax record a name over 100 bytes (or not ASCII) needs.
fn header(out: &mut Vec<u8>, name: &str, mode: u64, size: u64, mtime: u64, kind: u8) {
    if name.len() > 100 || !name.is_ascii() {
        let body = format!(" path={name}\n");
        let mut n = body.len();
        while n != body.len() + n.to_string().len() {
            n = body.len() + n.to_string().len();
        }
        let record = format!("{n}{body}");
        out.extend_from_slice(&ustar("././@PaxHeader", 0, record.len() as u64, 0, b'x'));
        out.extend_from_slice(record.as_bytes());
        pad(out);
    }
    let ascii: String = name.chars().map(|c| if c.is_ascii() { c } else { '?' }).collect();
    out.extend_from_slice(&ustar(&ascii, mode, size, mtime, kind));
}

/// Where the last block with anything in it ends, looking at the last 64 KiB of @f (@size long).
fn data_end(f: &mut File, size: u64) -> Result<u64, String> {
    let from = size.saturating_sub(TAIL);
    f.seek(SeekFrom::Start(from)).map_err(|e| e.to_string())?;
    let mut tail = Vec::new();
    f.read_to_end(&mut tail).map_err(|e| e.to_string())?;
    let mut i = tail.len();
    while i >= BLOCK && tail[i - BLOCK..i].iter().all(|b| *b == 0) {
        i -= BLOCK;
    }
    Ok(from + i as u64)
}

pub struct Done {
    pub bytes: u64,
    /// The folders and files added (what the manifest's entries count grows by).
    pub members: usize,
}

/// data.seed @seed with the rooms of @rooms (the six folders) and the tree of @extra (preferences/...) behind its members,
/// every member's time @mtime. The seed is rewritten in place: its end marker goes, the members are added, 1024 zero bytes close it.
pub fn append(seed: &Path, rooms: &Path, extra: &Path, mtime: u64) -> Result<Done, String> {
    let (mut dirs, mut files, mut seen) = (Vec::new(), Vec::new(), HashSet::new());
    walk(rooms, ROOMS_BASE, &mut dirs, &mut seen, &mut files)?;
    walk(extra, "", &mut dirs, &mut seen, &mut files)?;
    let io = |e: std::io::Error| format!("{}: {e}", seed.display());
    let mut f = fs::OpenOptions::new().read(true).write(true).open(seed).map_err(io)?;
    let size = f.metadata().map_err(io)?.len();
    let end = data_end(&mut f, size)?;
    f.set_len(end).map_err(io)?;
    f.seek(SeekFrom::Start(end)).map_err(io)?;
    // what is written, up to the last block with anything in it: the zero blocks behind that are Python's strip of tarfile's end
    let mut written = end;
    let mut zeros: u64 = 0;
    let mut put = |f: &mut File, b: &[u8]| -> Result<(), String> {
        for block in b.chunks(BLOCK) {
            if block.iter().all(|x| *x == 0) {
                zeros += block.len() as u64;
                continue;
            }
            while zeros > 0 {
                let k = zeros.min(BLOCK as u64);
                f.write_all(&[0u8; BLOCK][..k as usize]).map_err(io)?;
                zeros -= k;
                written += k;
            }
            f.write_all(block).map_err(io)?;
            written += block.len() as u64;
        }
        Ok(())
    };
    let mut members = 0;
    let mut head = Vec::new();
    for d in dirs.iter().filter(|d| !THERE.contains(&d.as_str())) {
        head.clear();
        header(&mut head, &format!("{d}/"), 0o755, 0, mtime, b'5');
        put(&mut f, &head)?;
        members += 1;
    }
    let mut buf = vec![0u8; 1 << 20];
    for (name, src) in &files {
        let mut g = File::open(src).map_err(|e| format!("{}: {e}", src.display()))?;
        let len = g.metadata().map_err(|e| e.to_string())?.len();
        head.clear();
        header(&mut head, name, 0o644, len, mtime, b'0');
        put(&mut f, &head)?;
        let mut left = len;
        while left > 0 {
            let k = left.min(buf.len() as u64) as usize;
            g.read_exact(&mut buf[..k]).map_err(|e| format!("{}: {e}", src.display()))?;
            left -= k as u64;
            // (every piece but the last is a whole number of blocks; the last is padded to one)
            let whole = k.next_multiple_of(BLOCK);
            buf[k..whole].fill(0);
            put(&mut f, &buf[..whole])?;
        }
        members += 1;
    }
    f.write_all(&[0u8; 2 * BLOCK]).map_err(io)?;
    f.flush().map_err(io)?;
    Ok(Done { bytes: written + 2 * BLOCK as u64, members })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tmp(name: &str) -> PathBuf {
        let p = std::env::temp_dir().join(format!("asoft-seedrooms-{name}-{}", std::process::id()));
        let _ = fs::remove_dir_all(&p);
        fs::create_dir_all(&p).unwrap();
        p
    }

    #[test]
    fn a_long_name_gets_a_pax_record() {
        let mut out = Vec::new();
        let name = "a/".repeat(60);
        header(&mut out, &name, 0o755, 0, 1, b'5');
        assert_eq!(out.len(), 3 * BLOCK);
        assert_eq!(&out[..14], b"././@PaxHeader");
        assert_eq!(&out[BLOCK..BLOCK + 9], b"130 path=");
        assert_eq!(out[2 * BLOCK + 156], b'5');
    }

    #[test]
    fn folders_come_first_and_the_seed_is_closed_with_two_blocks() {
        let t = tmp("order");
        fs::create_dir_all(t.join("rooms/B/AssetData")).unwrap();
        fs::create_dir_all(t.join("rooms/A")).unwrap();
        fs::create_dir_all(t.join("extra/preferences/FeatureFlags")).unwrap();
        fs::write(t.join("rooms/B/AssetData/x"), [0u8; 1024]).unwrap();
        fs::write(t.join("rooms/A/y"), b"y").unwrap();
        fs::write(t.join("extra/preferences/FeatureFlags/z"), b"z").unwrap();
        // an old seed: one block of content, its end marker and padding
        let mut old = vec![7u8; BLOCK];
        old.resize(10240, 0);
        fs::write(t.join("data.seed"), &old).unwrap();
        let d = append(&t.join("data.seed"), &t.join("rooms"), &t.join("extra"), 5).unwrap();
        let got = fs::read(t.join("data.seed")).unwrap();
        assert_eq!(got.len() as u64, d.bytes);
        assert_eq!(&got[..BLOCK], &old[..BLOCK]);
        assert!(got[got.len() - 1024..].iter().all(|b| *b == 0));
        // MobileAsset and two folders under it, and preferences, are not written again
        assert_eq!(d.members, (ROOMS_BASE.split('/').count() - 3) + 3 + 1 + 3);
        let _ = fs::remove_dir_all(&t);
    }
}
