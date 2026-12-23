//! `ios7-root`: the HFS+ root volume out of an iOS 7 root file system DMG. The DMG is a FileVault v2 image ("encrcdsa": AES-128
//! CBC in blocks, each block's IV the HMAC-SHA1 of its number) of a UDIF disk image with an Apple partition map; the Apple_HFSX
//! partition is written out as a raw image. Blocks are decrypted as they are read, so no decrypted copy of the DMG is made.
//! The UDIF layout is in HostedUdif.java.

use crate::ios7::progress;
use crate::ios7_hfs::{be32, be64};
use crate::plist::{self, P};
use aes::cipher::{BlockDecrypt, KeyInit};
use aes::Aes128;
use rayon::prelude::*;
use sha1::{Digest, Sha1};
use std::fs::File;
use std::io::Read;
use std::os::unix::fs::FileExt;
use std::path::PathBuf;

const SECTOR: u64 = 512;
const MAX_CHUNK: u64 = 64 << 20;

#[derive(clap::Args, Debug)]
pub struct Args {
    /// Apple's root file system DMG, as the IPSW holds it (encrypted)
    #[arg(long)]
    pub dmg: PathBuf,
    /// A file with the image's key: 72 hex characters (the AES key, then the HMAC key)
    #[arg(long)]
    pub key_file: PathBuf,
    /// The raw HFS+ volume to write
    #[arg(long)]
    pub out: PathBuf,
}

pub fn main(a: Args) -> i32 {
    match run(&a) {
        Ok(()) => 0,
        Err(e) => {
            eprintln!("ios7-root: {e}");
            1
        }
    }
}

fn hmac_sha1(key: &[u8], data: &[u8]) -> [u8; 20] {
    let (mut ipad, mut opad) = ([0x36u8; 64], [0x5cu8; 64]);
    for (i, k) in key.iter().enumerate() {
        ipad[i] ^= k;
        opad[i] ^= k;
    }
    let inner = Sha1::new().chain_update(ipad).chain_update(data).finalize();
    let mut out = [0; 20];
    out.copy_from_slice(&Sha1::new().chain_update(opad).chain_update(inner).finalize());
    out
}

/// The key file's 36 bytes. Its text is never put in a message.
pub fn read_key(text: &str) -> Result<[u8; 36], String> {
    let t = text.trim();
    let bad = || "the key file does not hold 72 hex characters".to_string();
    if t.len() != 72 || !t.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err(bad());
    }
    let mut key = [0; 36];
    for (i, k) in key.iter_mut().enumerate() {
        *k = u8::from_str_radix(&t[2 * i..2 * i + 2], 16).map_err(|_| bad())?;
    }
    Ok(key)
}

/// The decrypted view of an encrcdsa v2 file.
pub struct Encrypted {
    file: File,
    aes: Aes128,
    hmac_key: [u8; 20],
    block: u64,
    data_at: u64,
    pub size: u64,
}

impl Encrypted {
    pub fn open(path: &str, key: &[u8; 36]) -> Result<Encrypted, String> {
        let file = File::open(path).map_err(|e| format!("{path}: {e}"))?;
        let mut h = [0u8; 76];
        file.read_exact_at(&mut h, 0).map_err(|e| format!("{path}: {e}"))?;
        if &h[..8] != b"encrcdsa" || be32(&h, 8) != 2 {
            return Err(format!("{path}: not an encrypted disk image of version 2 (encrcdsa)"));
        }
        let (block, size, data_at) = (be32(&h, 52) as u64, be64(&h, 56), be64(&h, 64));
        if block < 16 || block % 16 != 0 || block > 1 << 20 || size == 0 {
            return Err(format!("{path}: a damaged header"));
        }
        let len = file.metadata().map_err(|e| format!("{path}: {e}"))?.len();
        if data_at.checked_add(size.div_ceil(16) * 16).is_none_or(|end| end > len) {
            return Err(format!("{path}: the file is cut short"));
        }
        let mut hmac_key = [0; 20];
        hmac_key.copy_from_slice(&key[16..]);
        let aes = Aes128::new_from_slice(&key[..16]).map_err(|_| "the AES key".to_string())?;
        Ok(Encrypted { file, aes, hmac_key, block, data_at, size })
    }

    fn decrypt(&self, number: u64, data: &mut [u8]) {
        let iv = hmac_sha1(&self.hmac_key, &(number as u32).to_be_bytes());
        let mut prev = [0u8; 16];
        prev.copy_from_slice(&iv[..16]);
        for b in data.chunks_exact_mut(16) {
            let mut cipher = [0u8; 16];
            cipher.copy_from_slice(b);
            self.aes.decrypt_block(aes::Block::from_mut_slice(b));
            for (x, p) in b.iter_mut().zip(prev) {
                *x ^= p;
            }
            prev = cipher;
        }
    }

    pub fn read_at(&self, off: u64, buf: &mut [u8]) -> Result<(), String> {
        if off.checked_add(buf.len() as u64).is_none_or(|e| e > self.size) {
            return Err("a read past the end of the disk image".into());
        }
        if buf.is_empty() {
            return Ok(());
        }
        let first = off / self.block;
        let last = (off + buf.len() as u64 - 1) / self.block;
        let mut data = vec![0u8; ((last - first + 1) * self.block) as usize];
        let at = self.data_at + first * self.block;
        // the last block of the image may be shorter than the others
        let mut got = 0;
        while got < data.len() {
            match self.file.read_at(&mut data[got..], at + got as u64).map_err(|e| format!("reading the disk image: {e}"))? {
                0 => break,
                n => got += n,
            }
        }
        data.truncate(got & !15);
        data.par_chunks_mut(self.block as usize).enumerate().for_each(|(i, b)| self.decrypt(first + i as u64, b));
        let from = (off - first * self.block) as usize;
        buf.copy_from_slice(data.get(from..from + buf.len()).ok_or("the disk image is cut short")?);
        Ok(())
    }
}

struct Chunk {
    kind: u32,
    sector: u64,
    sectors: u64,
    at: u64,
    len: u64,
}

struct Partition {
    name: String,
    sectors: u64,
    crc32: Option<u32>,
    chunks: Vec<Chunk>,
}

fn partitions(img: &Encrypted) -> Result<Vec<Partition>, String> {
    let end = img.size.checked_sub(512).ok_or("the decrypted image is too small")?;
    let mut koly = [0u8; 512];
    img.read_at(end, &mut koly)?;
    if &koly[..4] != b"koly" {
        return Err("no UDIF trailer after decryption: the key is not this image's".into());
    }
    let (fork_at, xml_at, xml_len) = (be64(&koly, 0x18), be64(&koly, 0xd8), be64(&koly, 0xe0));
    if xml_len == 0 || xml_len > MAX_CHUNK || xml_at.checked_add(xml_len).is_none_or(|e| e > end) {
        return Err("the UDIF trailer's property list is outside the file".into());
    }
    let mut xml = vec![0; xml_len as usize];
    img.read_at(xml_at, &mut xml)?;
    let plist = plist::parse_xml(&xml).map_err(|e| format!("the UDIF property list: {e}"))?;
    let Some(P::Array(blkx)) = plist.get("resource-fork").and_then(|r| r.get("blkx")) else {
        return Err("the UDIF property list has no resource-fork blkx".into());
    };
    let mut out = Vec::new();
    for entry in blkx {
        let name = match entry.get("Name").or_else(|| entry.get("CFName")) {
            Some(P::Str(s)) => s.clone(),
            _ => String::new(),
        };
        let Some(P::Data(m)) = entry.get("Data") else { return Err("a blkx entry has no Data".into()) };
        if m.len() < 204 || &m[..4] != b"mish" {
            return Err(format!("blkx \"{name}\": its block table does not start with mish"));
        }
        let (sectors, data_at) = (be64(m, 16), be64(m, 24));
        let crc32 = (be32(m, 64) == 2 && be32(m, 68) == 32).then(|| be32(m, 72));
        let count = be32(m, 200) as usize;
        if 204 + 40 * count > m.len() {
            return Err(format!("blkx \"{name}\": its block table is cut short"));
        }
        let mut chunks = Vec::new();
        for i in 0..count {
            let c = 204 + 40 * i;
            let kind = be32(m, c);
            if kind == 0xffff_ffff {
                break;
            }
            if kind == 0x7fff_fffe || kind == 0xffff_fffe {
                continue;
            }
            chunks.push(Chunk { kind, sector: be64(m, c + 8), sectors: be64(m, c + 16), at: fork_at.wrapping_add(data_at).wrapping_add(be64(m, c + 24)), len: be64(m, c + 32) });
        }
        out.push(Partition { name, sectors, crc32, chunks });
    }
    Ok(out)
}

fn run(a: &Args) -> Result<(), String> {
    progress(1, "Opening the system image");
    let key = read_key(&std::fs::read_to_string(&a.key_file).map_err(|e| format!("{}: {e}", a.key_file.display()))?)?;
    let img = Encrypted::open(a.dmg.to_str().ok_or("the image's path is not UTF-8")?, &key)?;
    let parts = partitions(&img)?;
    let mut hfs = parts.iter().filter(|p| p.name.contains("Apple_HFS"));
    let (Some(part), None) = (hfs.next(), hfs.next()) else { return Err("the image does not have exactly one HFS+ partition".into()) };
    let bytes = part.sectors.checked_mul(SECTOR).filter(|b| *b <= 64 << 30).ok_or("the partition's size")?;

    // written under another name: a file at --out is a whole one
    let mut tmp = a.out.clone().into_os_string();
    tmp.push(".part");
    let out = File::create(&tmp).map_err(|e| format!("{}: {e}", a.out.display()))?;
    let io = |e: std::io::Error| format!("writing {}: {e}", a.out.display());
    out.set_len(bytes).map_err(io)?;
    let mut crc = crc32fast::Hasher::new();
    let zeros = vec![0u8; 1 << 20];
    let (mut done, mut shown) = (0u64, 0u64);
    for c in &part.chunks {
        if c.sector.checked_add(c.sectors).is_none_or(|e| e > part.sectors) {
            return Err("a chunk outside its partition".into());
        }
        let want = c.sectors * SECTOR;
        let at = c.sector * SECTOR;
        match c.kind {
            // zeros: a hole; the table's CRC-32 counts them unless they are ignored (type 2)
            0 => {
                let mut left = want;
                while left > 0 {
                    let n = left.min(zeros.len() as u64);
                    crc.update(&zeros[..n as usize]);
                    left -= n;
                }
            }
            2 => {}
            1 => {
                if c.len != want {
                    return Err("a stored chunk of the wrong size".into());
                }
                let mut piece = vec![0u8; 1 << 20];
                let mut off = 0;
                while off < want {
                    let n = (want - off).min(piece.len() as u64) as usize;
                    img.read_at(c.at + off, &mut piece[..n])?;
                    crc.update(&piece[..n]);
                    write_sparse(&out, at + off, &piece[..n]).map_err(io)?;
                    off += n as u64;
                }
            }
            0x8000_0005 => {
                if want > MAX_CHUNK || c.len > MAX_CHUNK {
                    return Err("a zlib chunk too large".into());
                }
                let mut packed = vec![0u8; c.len as usize];
                img.read_at(c.at, &mut packed)?;
                let mut plain = Vec::with_capacity(want as usize);
                flate2::read::ZlibDecoder::new(&packed[..]).take(want + 1).read_to_end(&mut plain).map_err(|e| format!("a zlib chunk: {e}"))?;
                if plain.len() as u64 != want {
                    return Err(format!("a zlib chunk gave {} bytes, its sectors are {want}", plain.len()));
                }
                crc.update(&plain);
                write_sparse(&out, at, &plain).map_err(io)?;
            }
            other => return Err(format!("a chunk of type {other:#x} (ADC, bzip2, LZFSE or unknown), which is not decoded here")),
        }
        done += want;
        let pct = 2 + done.min(bytes) * 97 / bytes.max(1);
        if pct >= shown + 2 {
            shown = pct;
            progress(pct, &format!("Unpacking the system image ({} MB)", done >> 20));
        }
    }
    if let Some(want) = part.crc32 {
        let got = crc.finalize();
        if got != want {
            return Err(format!("the partition's CRC-32 is {got:08x}, its table says {want:08x}: the file is damaged"));
        }
    }
    let mut magic = [0u8; 2];
    File::open(&tmp).and_then(|f| f.read_exact_at(&mut magic, 1024)).map_err(io)?;
    if &magic != b"H+" && &magic != b"HX" {
        return Err("the partition is not an HFS+ volume".into());
    }
    out.sync_all().map_err(io)?;
    std::fs::rename(&tmp, &a.out).map_err(io)?;
    progress(100, "Done");
    Ok(())
}

/// Blocks of zeros stay holes.
fn write_sparse(f: &File, at: u64, data: &[u8]) -> std::io::Result<()> {
    for (i, b) in data.chunks(4096).enumerate() {
        if b.iter().any(|x| *x != 0) {
            f.write_all_at(b, at + 4096 * i as u64)?;
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use aes::cipher::BlockEncrypt;
    use std::io::Write;

    fn encrcdsa(plain: &[u8], key: &[u8; 36]) -> Vec<u8> {
        let mut out = vec![0u8; 0x1000];
        out[..8].copy_from_slice(b"encrcdsa");
        out[8..12].copy_from_slice(&2u32.to_be_bytes());
        out[52..56].copy_from_slice(&4096u32.to_be_bytes());
        out[56..64].copy_from_slice(&(plain.len() as u64).to_be_bytes());
        out[64..72].copy_from_slice(&0x1000u64.to_be_bytes());
        let aes = Aes128::new_from_slice(&key[..16]).unwrap();
        for (n, block) in plain.chunks(4096).enumerate() {
            let mut b = block.to_vec();
            b.resize(b.len().next_multiple_of(16), 0);
            let mut prev = hmac_sha1(&key[16..], &(n as u32).to_be_bytes())[..16].to_vec();
            for c in b.chunks_mut(16) {
                for (x, p) in c.iter_mut().zip(&prev) {
                    *x ^= p;
                }
                aes.encrypt_block(aes::Block::from_mut_slice(c));
                prev = c.to_vec();
            }
            out.extend(b);
        }
        out
    }

    #[test]
    fn hmac_of_rfc_2202() {
        let got = hmac_sha1(b"Jefe", b"what do ya want for nothing?");
        assert_eq!(&got[..4], &[0xef, 0xfc, 0xdf, 0x6a]);
    }

    /// A made-up key and a small disk: one HFS+ partition of a stored, a zlib, a zero and an ignored chunk.
    #[test]
    fn an_encrypted_udif_gives_its_hfs_partition() {
        let dir = std::env::temp_dir().join(format!("asoft-ios7-dmg-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let mut volume = vec![0u8; 64 * 512];
        volume[1024..1026].copy_from_slice(b"HX");
        for (i, b) in volume[8 * 512..16 * 512].iter_mut().enumerate() {
            *b = (i % 251) as u8;
        }
        let mut data = volume[..8 * 512].to_vec();
        let mut z = flate2::write::ZlibEncoder::new(Vec::new(), flate2::Compression::default());
        z.write_all(&volume[8 * 512..16 * 512]).unwrap();
        let z = z.finish().unwrap();
        let z_at = data.len() as u64;
        data.extend(&z);
        let chunks: [(u32, u64, u64, u64, u64); 5] =
            [(1, 0, 8, 0, 4096), (0x8000_0005, 8, 8, z_at, z.len() as u64), (0, 16, 40, 0, 0), (2, 56, 8, 0, 0), (0xffff_ffff, 64, 0, 0, 0)];
        let mut mish = vec![0u8; 204];
        mish[..4].copy_from_slice(b"mish");
        mish[16..24].copy_from_slice(&64u64.to_be_bytes());
        mish[64..68].copy_from_slice(&2u32.to_be_bytes());
        mish[68..72].copy_from_slice(&32u32.to_be_bytes());
        mish[72..76].copy_from_slice(&crc32fast::hash(&volume[..56 * 512]).to_be_bytes());
        mish[200..204].copy_from_slice(&5u32.to_be_bytes());
        for (kind, sector, n, at, len) in chunks {
            mish.extend(kind.to_be_bytes());
            mish.extend([0; 4]);
            for v in [sector, n, at, len] {
                mish.extend(v.to_be_bytes());
            }
        }
        use base64::Engine;
        let xml = format!(
            "<?xml version=\"1.0\"?>\n<plist version=\"1.0\"><dict><key>resource-fork</key><dict><key>blkx</key><array><dict><key>Name</key><string>disk image (Apple_HFSX : 3)</string><key>Data</key><data>{}</data></dict></array></dict></dict></plist>",
            base64::engine::general_purpose::STANDARD.encode(&mish)
        );
        let xml_at = data.len() as u64;
        data.extend(xml.as_bytes());
        let mut koly = vec![0u8; 512];
        koly[..4].copy_from_slice(b"koly");
        koly[0xd8..0xe0].copy_from_slice(&xml_at.to_be_bytes());
        koly[0xe0..0xe8].copy_from_slice(&(xml.len() as u64).to_be_bytes());
        data.extend(koly);
        let mut key = [0u8; 36];
        for (i, k) in key.iter_mut().enumerate() {
            *k = i as u8 * 7;
        }
        let dmg = dir.join("t.dmg");
        std::fs::write(&dmg, encrcdsa(&data, &key)).unwrap();
        let key_file = dir.join("t.key");
        std::fs::write(&key_file, key.iter().map(|b| format!("{b:02x}")).collect::<String>()).unwrap();
        let out = dir.join("t.hfsx");
        run(&Args { dmg: dmg.clone(), key_file: key_file.clone(), out: out.clone() }).unwrap();
        assert_eq!(std::fs::read(&out).unwrap(), volume);
        key[0] ^= 1;
        std::fs::write(&key_file, key.iter().map(|b| format!("{b:02x}")).collect::<String>()).unwrap();
        assert!(run(&Args { dmg, key_file, out }).unwrap_err().contains("not this image's"));
        std::fs::remove_dir_all(dir).unwrap();
    }
}
