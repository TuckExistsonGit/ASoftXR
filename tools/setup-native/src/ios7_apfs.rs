//! A small APFS writer: one container with one checkpoint and one volume, plain, unencrypted, case-sensitive (names compared
//! normalization-insensitively, as newfs_apfs of iOS makes such a volume), not sealed, no snapshots. [Image::create] makes one to be
//! mounted read-only, just large enough; [blank_blocks] makes an empty one to be written to, with the checkpoint areas newfs_apfs gives it. Layouts: Apple's "Apple File System Reference"; the values that are a matter of choice follow a volume newfs_apfs
//! made. File data comes first and is written as it arrives, each file in one extent; the trees, the object maps and the space
//! manager follow it, then free space.
//!
//!   block 0            a copy of the container superblock
//!   1 ..= 8            checkpoint descriptor area: checkpoint map, container superblock
//!   9 ..= 60           checkpoint data area: space manager, reaper, the two free queues
//!   61 ..              file data, then fs tree, volume object map, extent reference tree, snapshot metadata tree,
//!                      volume superblock, container object map, internal pool bitmaps, internal pool

use icu_normalizer::DecomposingNormalizerBorrowed;
use std::fs::File;
use std::os::unix::fs::FileExt;

pub const BS: usize = 4096;
const BS64: u64 = BS as u64;
const DESC_BASE: u64 = 1;

/// The checkpoint areas, and the container's size when it is given.
#[derive(Clone, Copy)]
struct Room {
    desc: u64,
    data: u64,
    total: Option<u64>,
}

/// A container that is only read: its one checkpoint and little more.
const READ_ONLY: Room = Room { desc: 8, data: 52, total: None };

impl Room {
    fn data_base(&self) -> u64 {
        DESC_BASE + self.desc
    }
    /// The first block that is allocated like any other.
    fn first(&self) -> u64 {
        self.data_base() + self.data
    }
}

/// The size of the hosted engine's Data store (xnuhost, blk.c: DATA_DEFAULT_BYTES), in blocks.
pub const STORE_BLOCKS: u64 = 8_388_608;
/// The areas newfs_apfs (iOS 16) gave a container of [STORE_BLOCKS] (read from one it made): each change of the volume writes a
/// checkpoint into them, the space manager's free queues included.
const STORE: Room = Room { desc: 188, data: 18_448, total: Some(STORE_BLOCKS) };
const XID: u64 = 2;

const BLOCKS_PER_CHUNK: u64 = 32768;
const CHUNKS_PER_CIB: u64 = 126;
const CIBS_PER_CAB: u32 = 507;
const IP_BM_BLOCKS: u64 = 16;

const OID_SPACEMAN: u64 = 1024;
const OID_REAPER: u64 = 1025;
const OID_VOLUME: u64 = 1026;
const OID_FQ_IP: u64 = 1027;
const OID_FQ_MAIN: u64 = 1028;
const OID_FS_FIRST: u64 = 1029;

const PHYSICAL: u32 = 0x4000_0000;
const EPHEMERAL: u32 = 0x8000_0000;
const VIRTUAL: u32 = 0;
const T_NX: u32 = 1;
const T_BTREE: u32 = 2;
const T_BTREE_NODE: u32 = 3;
const T_SPACEMAN: u32 = 5;
const T_CIB: u32 = 7;
const T_OMAP: u32 = 0xb;
const T_CPM: u32 = 0xc;
const T_FS: u32 = 0xd;
const T_REAPER: u32 = 0x11;
const ST_FREE_QUEUE: u32 = 9;
const ST_OMAP: u32 = 0xb;
const ST_FSTREE: u32 = 0xe;
const ST_BLOCKREF: u32 = 0xf;
const ST_SNAPMETA: u32 = 0x10;

pub const ROOT_INO: u64 = 2;
const PRIVATE_INO: u64 = 3;
/// The first inode number of user files.
pub const FIRST_INO: u64 = 16;

const J_INODE: u8 = 3;
const J_XATTR: u8 = 4;
const J_DSTREAM_ID: u8 = 6;
const J_FILE_EXTENT: u8 = 8;
const J_DIR_REC: u8 = 9;
/// Values of an attribute above this go into a stream of their own.
const XATTR_EMBEDDED_MAX: usize = 3804;

pub const S_IFMT: u16 = 0o170000;
pub const S_IFDIR: u16 = 0o040000;
pub const S_IFREG: u16 = 0o100000;
pub const S_IFLNK: u16 = 0o120000;

/// One entry of the volume. Inode numbers are [FIRST_INO] and up, in any order; the root folder is [ROOT_INO].
pub struct Node {
    pub id: u64,
    pub parent: u64,
    pub name: String,
    /// type and permissions
    pub mode: u16,
    pub uid: u32,
    pub gid: u32,
    /// a file's size and its first block (0 when empty)
    pub size: u64,
    pub start: u64,
    pub xattrs: Vec<(String, Vec<u8>)>,
    /// a link's target
    pub target: Option<String>,
}

pub struct VolumeSpec {
    pub name: String,
    pub uuid: [u8; 16],
    pub container_uuid: [u8; 16],
    /// Every time stamp of the volume, in nanoseconds since 1970.
    pub time: u64,
    pub root_mode: u16,
    pub root_uid: u32,
    pub root_gid: u32,
    pub root_xattrs: Vec<(String, Vec<u8>)>,
}

/// What was written.
#[derive(Debug)]
pub struct Made {
    pub blocks: u64,
    pub used: u64,
    pub data_blocks: u64,
    pub fs_nodes: usize,
}

pub fn fletcher64(block: &[u8]) -> u64 {
    let (mut a, mut b) = (0u64, 0u64);
    for words in block[8..].chunks(4096) {
        for w in words.chunks_exact(4) {
            a += u32::from_le_bytes(w.try_into().unwrap()) as u64;
            b += a;
        }
        a %= 0xffff_ffff;
        b %= 0xffff_ffff;
    }
    let c1 = 0xffff_ffff - (a + b) % 0xffff_ffff;
    let c2 = 0xffff_ffff - (a + c1) % 0xffff_ffff;
    c2 << 32 | c1
}

const fn crc32c_table() -> [u32; 256] {
    let mut t = [0u32; 256];
    let mut i = 0;
    while i < 256 {
        let mut c = i as u32;
        let mut k = 0;
        while k < 8 {
            c = if c & 1 != 0 { (c >> 1) ^ 0x82f6_3b78 } else { c >> 1 };
            k += 1;
        }
        t[i] = c;
        i += 1;
    }
    t
}
const CRC32C: [u32; 256] = crc32c_table();

/// name_len_and_hash of a directory record's key: the CRC-32C of the decomposed name's code points (22 bits) over its
/// length with the NUL (10 bits).
pub fn name_len_and_hash(name: &str) -> u32 {
    let nfd = DecomposingNormalizerBorrowed::new_nfd().normalize(name);
    let mut crc = 0xffff_ffffu32;
    for ch in nfd.chars() {
        for b in (ch as u32).to_le_bytes() {
            crc = CRC32C[((crc ^ b as u32) & 0xff) as usize] ^ (crc >> 8);
        }
    }
    (crc & 0x3f_ffff) << 10 | (name.len() as u32 + 1) & 0x3ff
}

struct Block(Vec<u8>);
/// The node limit of a free queue over @blocks blocks in a container of @total: apfs.kext (3288.2.1, spaceman_sanity_check) computes
/// it again at every mount and calls the container corrupt when it differs. 71 records fit a queue's leaf of 4 KiB.
fn fq_limit(blocks: u64, total: u64) -> u16 {
    let shift = if total < 0x4_0000 { 6 } else if total < 0x10_0000 { 5 } else { 4 };
    let records = (blocks + (1 << shift) - 1) >> shift;
    match records.div_ceil(71).min(512) {
        2 => 3,
        n => n as u16,
    }
}

#[test]
fn free_queue_limits_as_the_driver_computes_them() {
    assert_eq!((fq_limit(39, 392_457), fq_limit(392_457, 392_457)), (1, 173));
    assert_eq!((fq_limit(777, 8_388_608), fq_limit(8_388_608, 8_388_608)), (1, 512)); // a volume the driver made
}

impl Block {
    fn new() -> Block {
        Block(vec![0; BS])
    }
    fn u16(&mut self, at: usize, v: u16) {
        self.0[at..at + 2].copy_from_slice(&v.to_le_bytes());
    }
    fn u32(&mut self, at: usize, v: u32) {
        self.0[at..at + 4].copy_from_slice(&v.to_le_bytes());
    }
    fn u64(&mut self, at: usize, v: u64) {
        self.0[at..at + 8].copy_from_slice(&v.to_le_bytes());
    }
    fn bytes(&mut self, at: usize, v: &[u8]) {
        self.0[at..at + v.len()].copy_from_slice(v);
    }
    /// The object header and its checksum: the last thing done to a block.
    fn seal(mut self, oid: u64, kind: u32, subtype: u32) -> Vec<u8> {
        self.u64(8, oid);
        self.u64(16, XID);
        self.u32(24, kind);
        self.u32(28, subtype);
        let c = fletcher64(&self.0);
        self.u64(0, c);
        self.0
    }
}

// ------------------------------------------------------------------------------------------------------ B-trees

type Record = (Vec<u8>, Vec<u8>);

#[derive(Clone, Copy)]
struct TreeKind {
    /// Keys and values of one size: (key, leaf value).
    fixed: Option<(usize, usize)>,
    storage: u32,
    subtype: u32,
    info_flags: u32,
}

struct BuiltNode {
    oid: u64,
    paddr: u64,
    data: Vec<u8>,
}

struct Tree {
    root_oid: u64,
    nodes: Vec<BuiltNode>,
}

const NODE_HEAD: usize = 56;
const INFO: usize = 40;

/// The space of the table of contents for `n` entries.
fn toc_len(kind: &TreeKind, level: u16, n: usize) -> usize {
    match kind.fixed {
        Some((k, v)) => {
            let v = if level == 0 { v } else { 8 };
            (BS - NODE_HEAD) / (4 + k + v) * 4
        }
        None => n.max(1).div_ceil(8) * 8 * 8,
    }
}

/// Whether `n` entries of `bytes` key and value bytes fit a node.
fn fits(kind: &TreeKind, level: u16, n: usize, bytes: usize, root: bool) -> bool {
    let toc = toc_len(kind, level, n);
    let entry = if kind.fixed.is_some() { 4 } else { 8 };
    n * entry <= toc && toc + bytes <= BS - NODE_HEAD - if root { INFO } else { 0 }
}

/// Builds a tree bottom-up from records that are in order; `alloc` gives each node its object id and block. An empty tree is
/// one empty root leaf.
fn build_tree(kind: TreeKind, records: Vec<Record>, alloc: &mut dyn FnMut() -> (u64, u64)) -> Result<Tree, String> {
    let key_count = records.len() as u64;
    let mut longest_key = records.iter().map(|r| r.0.len()).max().unwrap_or(0);
    let mut longest_val = records.iter().map(|r| r.1.len()).max().unwrap_or(0);
    let mut nodes: Vec<BuiltNode> = Vec::new();
    let mut level = 0u16;
    let mut entries = records;
    loop {
        // the root when everything fits one node with the tree's info at its end
        let all: usize = entries.iter().map(|r| r.0.len() + r.1.len()).sum();
        let root = fits(&kind, level, entries.len(), all, true);
        let mut groups: Vec<std::ops::Range<usize>> = Vec::new();
        if root {
            groups.push(0..entries.len());
        } else {
            let (mut start, mut bytes) = (0, 0);
            for (i, r) in entries.iter().enumerate() {
                let size = r.0.len() + r.1.len();
                if !fits(&kind, level, 1, size, false) {
                    return Err(format!("a record of {size} bytes does not fit a tree node"));
                }
                if i > start && !fits(&kind, level, i - start + 1, bytes + size, false) {
                    groups.push(start..i);
                    start = i;
                    bytes = 0;
                }
                bytes += size;
            }
            groups.push(start..entries.len());
            // one group that leaves no room for the info: two, under a root of their own
            if groups.len() == 1 {
                let half = entries.len() / 2;
                groups = vec![0..half, half..entries.len()];
            }
        }
        let mut up = Vec::with_capacity(groups.len());
        for g in &groups {
            let (oid, paddr) = alloc();
            let part = &entries[g.clone()];
            let mut b = Block::new();
            let toc = toc_len(&kind, level, part.len());
            let keys = NODE_HEAD + toc;
            let vals = BS - if root { INFO } else { 0 };
            let mut flags = 0u16;
            if root {
                flags |= 1;
            }
            if level == 0 {
                flags |= 2;
            }
            if kind.fixed.is_some() {
                flags |= 4;
            }
            b.u16(32, flags);
            b.u16(34, level);
            b.u32(36, part.len() as u32);
            b.u16(40, 0);
            b.u16(42, toc as u16);
            let (mut kat, mut vat) = (0usize, 0usize);
            for (i, (k, v)) in part.iter().enumerate() {
                vat += v.len();
                b.bytes(keys + kat, k);
                b.bytes(vals - vat, v);
                if kind.fixed.is_some() {
                    b.u16(NODE_HEAD + 4 * i, kat as u16);
                    b.u16(NODE_HEAD + 4 * i + 2, vat as u16);
                } else {
                    let t = NODE_HEAD + 8 * i;
                    b.u16(t, kat as u16);
                    b.u16(t + 2, k.len() as u16);
                    b.u16(t + 4, vat as u16);
                    b.u16(t + 6, v.len() as u16);
                }
                kat += k.len();
            }
            b.u16(44, kat as u16);
            b.u16(46, (vals - vat - keys - kat) as u16);
            b.u16(48, 0xffff);
            b.u16(52, 0xffff);
            if root {
                let at = BS - INFO;
                let (k, v) = kind.fixed.unwrap_or((0, 0));
                if let Some((k, v)) = kind.fixed {
                    longest_key = k;
                    longest_val = v;
                }
                b.u32(at, kind.info_flags);
                b.u32(at + 4, BS as u32);
                b.u32(at + 8, k as u32);
                b.u32(at + 12, v as u32);
                b.u32(at + 16, longest_key as u32);
                b.u32(at + 20, longest_val as u32);
                b.u64(at + 24, key_count);
                b.u64(at + 32, nodes.len() as u64 + 1);
            }
            let otype = if root { T_BTREE } else { T_BTREE_NODE };
            let data = b.seal(oid, kind.storage | otype, kind.subtype);
            if !root {
                up.push((part[0].0.clone(), oid.to_le_bytes().to_vec()));
            }
            nodes.push(BuiltNode { oid, paddr, data });
        }
        if root {
            let root_oid = nodes.last().map(|n| n.oid).unwrap_or(0);
            return Ok(Tree { root_oid, nodes });
        }
        longest_val = longest_val.max(8);
        entries = up;
        level += 1;
    }
}

// ------------------------------------------------------------------------------------------------------ writing

/// The image as it is written: blocks handed out in order, zero blocks left as holes.
pub struct Image {
    file: File,
    next: u64,
    room: Room,
}

fn is_zero(b: &[u8]) -> bool {
    let (a, mid, c) = unsafe { b.align_to::<u128>() };
    a.iter().all(|x| *x == 0) && mid.iter().all(|x| *x == 0) && c.iter().all(|x| *x == 0)
}

/// A file's data on its way into the image: pieces of whole blocks, the last one of any length.
pub struct Extent {
    pub start: u64,
    pub len: u64,
}

impl Image {
    pub fn create(path: &str) -> Result<Image, String> {
        Image::with_room(path, READ_ONLY)
    }

    fn with_room(path: &str, room: Room) -> Result<Image, String> {
        let file = std::fs::OpenOptions::new().read(true).write(true).create(true).truncate(true).open(path).map_err(|e| format!("{path}: {e}"))?;
        Ok(Image { file, next: room.first(), room })
    }

    fn write_at(&self, at: u64, data: &[u8]) -> Result<(), String> {
        self.file.write_all_at(data, at).map_err(|e| format!("writing the image: {e}"))
    }

    fn put(&self, paddr: u64, block: &[u8]) -> Result<(), String> {
        self.write_at(paddr * BS64, block)
    }

    fn take(&mut self, blocks: u64) -> u64 {
        let at = self.next;
        self.next += blocks;
        at
    }

    /// The start of a new extent at the image's end.
    pub fn begin(&self) -> Extent {
        Extent { start: self.next, len: 0 }
    }

    /// Adds `data` to the extent that is being written (the one of the last [Image::begin]).
    pub fn append(&mut self, e: &mut Extent, data: &[u8]) -> Result<(), String> {
        if e.len % BS64 != 0 {
            return Err("a piece after one that did not end on a block".into());
        }
        let at = e.start * BS64 + e.len;
        // runs of blocks that are not all zeros
        let mut run = None;
        for (i, b) in data.chunks(BS).enumerate() {
            match (is_zero(b), run) {
                (false, None) => run = Some(i * BS),
                (true, Some(s)) => {
                    self.write_at(at + s as u64, &data[s..i * BS])?;
                    run = None;
                }
                _ => {}
            }
        }
        if let Some(s) = run {
            self.write_at(at + s as u64, &data[s..])?;
        }
        e.len += data.len() as u64;
        self.next = e.start + e.len.div_ceil(BS64);
        Ok(())
    }

    /// Writes the metadata of the volume over the data already in the image and closes it. `nodes` must have each parent
    /// that is not the root, and names that differ inside a folder.
    pub fn finish(mut self, spec: &VolumeSpec, mut nodes: Vec<Node>) -> Result<Made, String> {
        nodes.sort_by_key(|n| n.id);
        let mut next_ino = nodes.last().map_or(FIRST_INO, |n| n.id + 1).max(FIRST_INO);
        let mut children: std::collections::HashMap<u64, u32> = std::collections::HashMap::new();
        for n in &nodes {
            *children.entry(n.parent).or_default() += 1;
        }
        // (object id, type, order within the type, name) -> record
        let mut recs: Vec<((u64, u8, u64, Vec<u8>), Vec<u8>, Vec<u8>)> = Vec::new();
        // extent reference records by block
        let mut refs: Vec<(u64, u64, u64)> = Vec::new();
        let jkey = |id: u64, kind: u8| ((kind as u64) << 60 | id).to_le_bytes().to_vec();
        let (mut files, mut dirs, mut links, mut data_blocks) = (0u64, 0u64, 0u64, 0u64);
        let time = spec.time;

        let drec = |recs: &mut Vec<((u64, u8, u64, Vec<u8>), Vec<u8>, Vec<u8>)>, parent: u64, name: &str, id: u64, mode: u16| -> Result<(), String> {
            if name.is_empty() || name.len() > 255 || name.contains('\0') || name.contains('/') {
                return Err(format!("a name APFS cannot hold: {name:?}"));
            }
            let hash = name_len_and_hash(name);
            let mut key = jkey(parent, J_DIR_REC);
            key.extend(hash.to_le_bytes());
            key.extend(name.as_bytes());
            key.push(0);
            let dt: u16 = match mode & S_IFMT {
                S_IFDIR => 4,
                S_IFLNK => 10,
                _ => 8,
            };
            let mut val = id.to_le_bytes().to_vec();
            val.extend(time.to_le_bytes());
            val.extend(dt.to_le_bytes());
            recs.push(((parent, J_DIR_REC, hash as u64, name.as_bytes().to_vec()), key, val));
            Ok(())
        };
        let inode = |id: u64, parent: u64, name: &str, mode: u16, uid: u32, gid: u32, nchildren: u32, dstream: Option<(u64, u64)>| -> Vec<u8> {
            let mut v = Vec::with_capacity(160);
            for x in [parent, id, time, time, time, time, 0x8000] {
                v.extend(x.to_le_bytes());
            }
            v.extend(nchildren.to_le_bytes());
            v.extend(0u32.to_le_bytes()); // protection class
            v.extend(1u32.to_le_bytes()); // write generation
            v.extend(0u32.to_le_bytes()); // BSD flags
            v.extend(uid.to_le_bytes());
            v.extend(gid.to_le_bytes());
            v.extend(mode.to_le_bytes());
            v.extend(0u16.to_le_bytes());
            v.extend(0u64.to_le_bytes()); // uncompressed size
            let mut n = name.as_bytes().to_vec();
            n.push(0);
            let mut fields: Vec<(u8, u8, Vec<u8>)> = vec![(4, 0x02, n)];
            if let Some((size, alloced)) = dstream {
                let mut d = Vec::with_capacity(40);
                for x in [size, alloced, 0, size, 0] {
                    d.extend(u64::to_le_bytes(x));
                }
                fields.push((8, 0x20, d));
            }
            let used: usize = fields.iter().map(|f| f.2.len().div_ceil(8) * 8).sum();
            v.extend((fields.len() as u16).to_le_bytes());
            v.extend((used as u16).to_le_bytes());
            for f in &fields {
                v.push(f.0);
                v.push(f.1);
                v.extend((f.2.len() as u16).to_le_bytes());
            }
            for f in &fields {
                v.extend(&f.2);
                v.resize(v.len() + (f.2.len().div_ceil(8) * 8 - f.2.len()), 0);
            }
            v
        };
        let extent = |recs: &mut Vec<((u64, u8, u64, Vec<u8>), Vec<u8>, Vec<u8>)>, refs: &mut Vec<(u64, u64, u64)>, id: u64, start: u64, blocks: u64| {
            recs.push(((id, J_DSTREAM_ID, 0, Vec::new()), jkey(id, J_DSTREAM_ID), 1u32.to_le_bytes().to_vec()));
            let mut key = jkey(id, J_FILE_EXTENT);
            key.extend(0u64.to_le_bytes());
            let mut val = (blocks * BS64).to_le_bytes().to_vec();
            val.extend(start.to_le_bytes());
            val.extend(0u64.to_le_bytes());
            recs.push(((id, J_FILE_EXTENT, 0, Vec::new()), key, val));
            refs.push((start, blocks, id));
        };

        // the root and the private folder, under object 1
        drec(&mut recs, 1, "root", ROOT_INO, S_IFDIR)?;
        drec(&mut recs, 1, "private-dir", PRIVATE_INO, S_IFDIR)?;
        let root_children = children.get(&ROOT_INO).copied().unwrap_or(0);
        recs.push(((ROOT_INO, J_INODE, 0, Vec::new()), jkey(ROOT_INO, J_INODE), inode(ROOT_INO, 1, "root", S_IFDIR | spec.root_mode, spec.root_uid, spec.root_gid, root_children, None)));
        recs.push(((PRIVATE_INO, J_INODE, 0, Vec::new()), jkey(PRIVATE_INO, J_INODE), inode(PRIVATE_INO, 1, "private-dir", S_IFDIR | 0o644, 0, 0, 0, None)));

        let mut xattrs: Vec<(u64, String, Vec<u8>, u16)> = spec.root_xattrs.iter().map(|(n, v)| (ROOT_INO, n.clone(), v.clone(), 0)).collect();
        for n in nodes {
            if n.id < FIRST_INO {
                return Err(format!("{}: inode number {}", n.name, n.id));
            }
            let kind = n.mode & S_IFMT;
            let mut dstream = None;
            let mut nchildren = 1;
            match kind {
                S_IFDIR => {
                    dirs += 1;
                    nchildren = children.get(&n.id).copied().unwrap_or(0);
                }
                S_IFLNK => links += 1,
                S_IFREG => {
                    files += 1;
                    if n.size > 0 {
                        let blocks = n.size.div_ceil(BS64);
                        data_blocks += blocks;
                        dstream = Some((n.size, blocks * BS64));
                        extent(&mut recs, &mut refs, n.id, n.start, blocks);
                    }
                }
                _ => return Err(format!("{}: not a file, folder or link", n.name)),
            }
            drec(&mut recs, n.parent, &n.name, n.id, n.mode)?;
            recs.push(((n.id, J_INODE, 0, Vec::new()), jkey(n.id, J_INODE), inode(n.id, n.parent, &n.name, n.mode, n.uid, n.gid, nchildren, dstream)));
            if let Some(t) = &n.target {
                let mut v = t.as_bytes().to_vec();
                v.push(0);
                xattrs.push((n.id, "com.apple.fs.symlink".into(), v, 4));
            }
            xattrs.extend(n.xattrs.into_iter().map(|(name, v)| (n.id, name, v, 0)));
        }
        for (id, name, value, flags) in xattrs {
            if name.is_empty() || name.len() > 127 || name.contains('\0') {
                return Err(format!("an attribute name APFS cannot hold: {name:?}"));
            }
            let mut key = jkey(id, J_XATTR);
            key.extend((name.len() as u16 + 1).to_le_bytes());
            key.extend(name.as_bytes());
            key.push(0);
            let val = if value.len() <= XATTR_EMBEDDED_MAX {
                let mut v = (flags | 2).to_le_bytes().to_vec();
                v.extend((value.len() as u16).to_le_bytes());
                v.extend(&value);
                v
            } else {
                let stream = next_ino;
                next_ino += 1;
                let blocks = (value.len() as u64).div_ceil(BS64);
                let mut e = self.begin();
                self.append(&mut e, &value)?;
                data_blocks += blocks;
                extent(&mut recs, &mut refs, stream, e.start, blocks);
                let mut v = (flags | 1).to_le_bytes().to_vec();
                v.extend(48u16.to_le_bytes());
                for x in [stream, value.len() as u64, blocks * BS64, 0, value.len() as u64, 0] {
                    v.extend(x.to_le_bytes());
                }
                v
            };
            recs.push(((id, J_XATTR, 0, name.into_bytes()), key, val));
        }
        recs.sort_by(|a, b| a.0.cmp(&b.0));
        if let Some(w) = recs.windows(2).find(|w| w[0].0 == w[1].0) {
            return Err(format!("two records of one key (object {}, {:?})", w[0].0 .0, String::from_utf8_lossy(&w[0].0 .3)));
        }
        let records: Vec<Record> = recs.into_iter().map(|(_, k, v)| (k, v)).collect();

        // the file-system tree: virtual nodes
        let mut oid = OID_FS_FIRST;
        let fs_kind = TreeKind { fixed: None, storage: VIRTUAL, subtype: ST_FSTREE, info_flags: 0x42 };
        let mut next = self.next;
        let fs = build_tree(fs_kind, records, &mut || {
            let r = (oid, next);
            oid += 1;
            next += 1;
            r
        })?;
        self.next = next;
        for n in &fs.nodes {
            self.put(n.paddr, &n.data)?;
        }
        let next_oid = oid;
        let fs_nodes = fs.nodes.len();

        // the volume's object map
        let omap_kind = TreeKind { fixed: Some((16, 16)), storage: PHYSICAL, subtype: ST_OMAP, info_flags: 0x12 };
        let mappings: Vec<Record> = fs
            .nodes
            .iter()
            .map(|n| {
                let mut k = n.oid.to_le_bytes().to_vec();
                k.extend(XID.to_le_bytes());
                let mut v = 0u32.to_le_bytes().to_vec();
                v.extend((BS as u32).to_le_bytes());
                v.extend(n.paddr.to_le_bytes());
                (k, v)
            })
            .collect();
        let (vol_omap, vol_omap_nodes) = self.omap(omap_kind, mappings, 0)?;

        // the extent reference tree
        refs.sort_unstable();
        let ref_records: Vec<Record> = refs
            .iter()
            .map(|(start, blocks, owner)| {
                let k = (2u64 << 60 | start).to_le_bytes().to_vec();
                let mut v = (1u64 << 60 | blocks).to_le_bytes().to_vec();
                v.extend(owner.to_le_bytes());
                v.extend(1u32.to_le_bytes());
                (k, v)
            })
            .collect();
        let ref_kind = TreeKind { fixed: None, storage: PHYSICAL, subtype: ST_BLOCKREF, info_flags: 0x52 };
        let extref = self.physical_tree(ref_kind, ref_records)?;
        // the snapshot metadata tree: empty
        let snap_kind = TreeKind { fixed: None, storage: PHYSICAL, subtype: ST_SNAPMETA, info_flags: 0x52 };
        let snap = self.physical_tree(snap_kind, Vec::new())?;

        // the volume superblock
        let vsb_at = self.take(1);
        let mut v = Block::new();
        v.bytes(32, b"APSB");
        v.u32(36, 0); // the volume's place in the container's list
        v.u64(40, 2); // features: hard link map records
        v.u64(56, 8); // incompatible: normalization-insensitive names (and case-sensitive: bit 0 clear)
        let alloc = data_blocks + fs_nodes as u64 + vol_omap_nodes + 1 + extref.1 + snap.1;
        v.u64(88, alloc);
        v.u16(96, 5); // the metadata crypto state newfs writes for an unencrypted volume
        v.u32(104, 6);
        v.u16(112, 1);
        v.u32(116, VIRTUAL | T_BTREE);
        v.u32(120, PHYSICAL | T_BTREE);
        v.u32(124, PHYSICAL | T_BTREE);
        v.u64(128, vol_omap);
        v.u64(136, fs.root_oid);
        v.u64(144, extref.0);
        v.u64(152, snap.0);
        v.u64(176, next_ino);
        v.u64(184, files);
        v.u64(192, dirs);
        v.u64(200, links);
        v.u64(224, data_blocks);
        v.bytes(240, &spec.uuid);
        v.u64(256, time);
        v.u64(264, 1); // unencrypted
        v.bytes(272, b"asoft-setup (ios7-image)");
        v.u64(304, time);
        v.u64(312, XID);
        if spec.name.len() > 255 {
            return Err("the volume's name is too long".into());
        }
        v.bytes(704, spec.name.as_bytes());
        v.u32(960, 3); // next document id
        v.u64(984, FIRST_INO); // clone id epoch
        v.u32(1040, PHYSICAL | T_BTREE); // file extent tree and reserved object: their types (there is neither)
        v.u32(1044, PHYSICAL | T_BTREE);
        let vsb = v.seal(OID_VOLUME, VIRTUAL | T_FS, 0);
        self.put(vsb_at, &vsb)?;

        // the container's object map: the volume
        let mut k = OID_VOLUME.to_le_bytes().to_vec();
        k.extend(XID.to_le_bytes());
        let mut val = 0u32.to_le_bytes().to_vec();
        val.extend((BS as u32).to_le_bytes());
        val.extend(vsb_at.to_le_bytes());
        let (nx_omap, _) = self.omap(omap_kind, vec![(k, val)], 1)?;

        self.container(spec, nx_omap, next_oid, data_blocks, fs_nodes)
    }

    /// A tree of physical nodes: (the root's block, the number of nodes).
    fn physical_tree(&mut self, kind: TreeKind, records: Vec<Record>) -> Result<(u64, u64), String> {
        let mut next = self.next;
        let t = build_tree(kind, records, &mut || {
            next += 1;
            (next - 1, next - 1)
        })?;
        self.next = next;
        for n in &t.nodes {
            self.put(n.paddr, &n.data)?;
        }
        Ok((t.root_oid, t.nodes.len() as u64))
    }

    /// An object map and its tree: (the map's block, the tree's node count).
    fn omap(&mut self, kind: TreeKind, records: Vec<Record>, flags: u32) -> Result<(u64, u64), String> {
        let at = self.take(1);
        let (root, nodes) = self.physical_tree(kind, records)?;
        let mut o = Block::new();
        o.u32(32, flags); // 1: the container's, kept by hand
        o.u32(40, PHYSICAL | T_BTREE);
        o.u32(44, PHYSICAL | T_BTREE);
        o.u64(48, root);
        let b = o.seal(at, PHYSICAL | T_OMAP, 0);
        self.put(at, &b)?;
        Ok((at, nodes))
    }

    /// The space manager, the reaper, the checkpoint and the container superblock.
    fn container(self, spec: &VolumeSpec, nx_omap: u64, next_oid: u64, data_blocks: u64, fs_nodes: usize) -> Result<Made, String> {
        let ip_bm_base = self.next;
        // the size: what is used and about 5 % free; the space manager's own room depends on it
        let mut total = self.room.total.unwrap_or(ip_bm_base);
        let (mut chunks, mut cibs, mut used);
        loop {
            chunks = total.div_ceil(BLOCKS_PER_CHUNK);
            cibs = chunks.div_ceil(CHUNKS_PER_CIB);
            used = ip_bm_base + IP_BM_BLOCKS + 3 * (chunks + cibs);
            let want = self.room.total.unwrap_or(used + (used / 20).max(2048));
            if want == total {
                break;
            }
            total = want;
        }
        let ip_base = ip_bm_base + IP_BM_BLOCKS;
        let ip_blocks = 3 * (chunks + cibs);
        if ip_blocks > BS64 * 8 || cibs > 64 {
            return Err("the volume is too large for this writer".into());
        }
        let used_chunks = used.div_ceil(BLOCKS_PER_CHUNK);

        // the internal pool: the chunk info blocks, then a bitmap for each chunk with blocks in use
        for c in 0..cibs {
            let at = ip_base + c;
            let mut b = Block::new();
            b.u32(32, c as u32);
            let first = c * CHUNKS_PER_CIB;
            let n = (chunks - first).min(CHUNKS_PER_CIB);
            b.u32(36, n as u32);
            for i in 0..n {
                let chunk = first + i;
                let start = chunk * BLOCKS_PER_CHUNK;
                let count = (total - start).min(BLOCKS_PER_CHUNK);
                let taken = used.saturating_sub(start).min(count);
                let e = 40 + 32 * i as usize;
                b.u64(e, XID);
                b.u64(e + 8, start);
                b.u32(e + 16, count as u32);
                b.u32(e + 20, (count - taken) as u32);
                b.u64(e + 24, if taken > 0 { ip_base + cibs + chunk } else { 0 });
            }
            let block = b.seal(at, PHYSICAL | T_CIB, 0);
            self.put(at, &block)?;
        }
        for chunk in 0..used_chunks {
            let start = chunk * BLOCKS_PER_CHUNK;
            let taken = (used - start).min(BLOCKS_PER_CHUNK) as usize;
            let mut bm = vec![0u8; BS];
            set_bits(&mut bm, taken);
            self.put(ip_base + cibs + chunk, &bm)?;
        }
        // the internal pool's own bitmap, in the first of its 16 places
        let mut bm = vec![0u8; BS];
        set_bits(&mut bm, (cibs + used_chunks) as usize);
        self.put(ip_bm_base, &bm)?;

        // the space manager
        let mut s = Block::new();
        s.u32(32, BS as u32);
        s.u32(36, BLOCKS_PER_CHUNK as u32);
        s.u32(40, CHUNKS_PER_CIB as u32);
        s.u32(44, CIBS_PER_CAB);
        const ARRAYS: usize = 2520;
        let addr = ARRAYS + 8 + 8 + 2 * IP_BM_BLOCKS as usize;
        s.u64(48, total);
        s.u64(56, chunks);
        s.u32(64, cibs as u32);
        s.u64(72, total - used);
        s.u32(80, addr as u32);
        s.u32(128, (addr + 8 * cibs as usize) as u32); // the second device's array: none
        s.u32(144, 1); // versioned
        s.u32(148, IP_BM_BLOCKS as u32);
        s.u64(152, ip_blocks);
        s.u32(160, 1);
        s.u32(164, IP_BM_BLOCKS as u32);
        s.u64(168, ip_bm_base);
        s.u64(176, ip_base);
        // the free queues: empty
        s.u64(208, OID_FQ_IP);
        s.u16(224, fq_limit(ip_blocks, total));
        s.u64(248, OID_FQ_MAIN);
        s.u16(264, fq_limit(total, total));
        s.u16(320, 1); // the first free bitmap place
        s.u16(322, IP_BM_BLOCKS as u16 - 1); // the last
        s.u32(324, ARRAYS as u32);
        s.u32(328, ARRAYS as u32 + 8);
        s.u32(332, ARRAYS as u32 + 16);
        s.u32(336, 1);
        s.u32(340, ARRAYS as u32);
        s.u64(ARRAYS, XID); // the bitmap's transaction
        s.u16(ARRAYS + 8, 0); // and its place
        for i in 0..IP_BM_BLOCKS as usize {
            let next = if i == 0 || i == IP_BM_BLOCKS as usize - 1 { 0xffff } else { i as u16 + 1 };
            s.u16(ARRAYS + 16 + 2 * i, next);
        }
        for c in 0..cibs {
            s.u64(addr + 8 * c as usize, ip_base + c);
        }
        let spaceman = s.seal(OID_SPACEMAN, EPHEMERAL | T_SPACEMAN, 0);

        let mut r = Block::new();
        r.u64(32, 1); // the next reap id
        r.u32(64, 1);
        r.u32(108, BS as u32 - 112);
        let reaper = r.seal(OID_REAPER, EPHEMERAL | T_REAPER, 0);

        let queue = |oid: u64| -> Result<Vec<u8>, String> {
            let kind = TreeKind { fixed: Some((16, 8)), storage: EPHEMERAL, subtype: ST_FREE_QUEUE, info_flags: 0x0e };
            let mut t = build_tree(kind, Vec::new(), &mut || (oid, 0))?;
            Ok(t.nodes.remove(0).data)
        };
        let ephemerals: [(u64, u32, u32, Vec<u8>); 4] = [
            (OID_SPACEMAN, EPHEMERAL | T_SPACEMAN, 0, spaceman),
            (OID_REAPER, EPHEMERAL | T_REAPER, 0, reaper),
            (OID_FQ_IP, EPHEMERAL | T_BTREE, ST_FREE_QUEUE, queue(OID_FQ_IP)?),
            (OID_FQ_MAIN, EPHEMERAL | T_BTREE, ST_FREE_QUEUE, queue(OID_FQ_MAIN)?),
        ];
        let mut map = Block::new();
        map.u32(32, 1); // the last map of the checkpoint
        map.u32(36, ephemerals.len() as u32);
        for (i, (oid, kind, subtype, data)) in ephemerals.iter().enumerate() {
            let paddr = self.room.data_base() + i as u64;
            self.put(paddr, data)?;
            let e = 40 + 40 * i;
            map.u32(e, *kind);
            map.u32(e + 4, *subtype);
            map.u32(e + 8, BS as u32);
            map.u64(e + 24, *oid);
            map.u64(e + 32, paddr);
        }
        let map = map.seal(DESC_BASE, PHYSICAL | T_CPM, 0);
        self.put(DESC_BASE, &map)?;

        let mut n = Block::new();
        n.bytes(32, b"NXSB");
        n.u32(36, BS as u32);
        n.u64(40, total);
        n.u64(64, 2); // incompatible: version 2
        n.bytes(72, &spec.container_uuid);
        n.u64(88, next_oid);
        n.u64(96, XID + 1);
        n.u32(104, self.room.desc as u32);
        n.u32(108, self.room.data as u32);
        n.u64(112, DESC_BASE);
        n.u64(120, self.room.data_base());
        n.u32(128, 2); // next free of the descriptor area
        n.u32(132, ephemerals.len() as u32);
        n.u32(136, 0);
        n.u32(140, 2);
        n.u32(144, 0);
        n.u32(148, ephemerals.len() as u32);
        n.u64(152, OID_SPACEMAN);
        n.u64(160, nx_omap);
        n.u64(168, OID_REAPER);
        n.u32(180, (total * BS64).div_ceil(512 << 20).clamp(1, 100) as u32);
        n.u64(184, OID_VOLUME);
        n.u64(1312, 8 << 32 | 4 << 16 | 1); // ephemeral info: at least 8 blocks, 4 per volume, version 1
        let nx = n.seal(1, EPHEMERAL | T_NX, 0);
        self.put(DESC_BASE + 1, &nx)?;
        self.put(0, &nx)?;
        self.file.set_len(total * BS64).map_err(|e| format!("sizing the image: {e}"))?;
        self.file.sync_all().map_err(|e| format!("writing the image: {e}"))?;
        Ok(Made { blocks: total, used, data_blocks, fs_nodes })
    }
}

/// The blocks of an empty container of [STORE_BLOCKS] with one empty volume, for a Data store that is written to: for each block that
/// is not all zeros its number (u64) and its 4096 bytes, block 0 (the container superblock) last. `scratch` is a file it makes and removes.
pub fn blank_blocks(scratch: &str, spec: &VolumeSpec) -> Result<Vec<u8>, String> {
    let made = Image::with_room(scratch, STORE)?.finish(spec, Vec::new());
    let read = made.and_then(|made| {
        let file = File::open(scratch).map_err(|e| format!("{scratch}: {e}"))?;
        let mut out = Vec::new();
        let mut block = vec![0u8; BS];
        for at in (1..made.used).chain([0]) {
            file.read_exact_at(&mut block, at * BS64).map_err(|e| format!("reading the blank container: {e}"))?;
            if !is_zero(&block) {
                out.extend(at.to_le_bytes());
                out.extend(&block);
            }
        }
        Ok(out)
    });
    let _ = std::fs::remove_file(scratch);
    read
}

#[test]
fn a_blank_store_is_what_newfs_apfs_makes_of_one() {
    let scratch = std::env::temp_dir().join(format!("asoft-blank-{}", std::process::id()));
    let spec = VolumeSpec { name: "Data".into(), uuid: [7; 16], container_uuid: [8; 16], time: 1, root_mode: 0o755, root_uid: 0, root_gid: 0, root_xattrs: Vec::new() };
    let out = blank_blocks(scratch.to_str().unwrap(), &spec).unwrap();
    assert!(!scratch.exists());
    let blocks: Vec<(u64, &[u8])> = out.chunks(8 + BS).map(|r| (u64::from_le_bytes(r[..8].try_into().unwrap()), &r[8..])).collect();
    let get = |n: u64| blocks.iter().find(|b| b.0 == n).unwrap().1;
    let u64_at = |b: &[u8], at: usize| u64::from_le_bytes(b[at..at + 8].try_into().unwrap());
    assert!(blocks.len() < 40, "{} blocks", blocks.len());
    let nx = blocks.last().unwrap();
    assert_eq!((nx.0, &nx.1[32..36], u64_at(nx.1, 40)), (0, &b"NXSB"[..], STORE_BLOCKS));
    assert_eq!((u64_at(nx.1, 104), u64_at(nx.1, 112), u64_at(nx.1, 120)), (18_448 << 32 | 188, 1, 189));
    assert_eq!(get(2), nx.1); // the checkpoint's own superblock
    let sm = get(189);
    // chunks, chunk info blocks, the pool's size and the free queues' limits, as in the container newfs_apfs made
    assert_eq!((u64_at(sm, 48), u64_at(sm, 56), sm[64], u64_at(sm, 152)), (STORE_BLOCKS, 256, 3, 777));
    assert_eq!((sm[224], u16::from_le_bytes([sm[264], sm[265]])), (1, 512));
}

fn set_bits(bm: &mut [u8], n: usize) {
    bm[..n / 8].fill(0xff);
    if n % 8 != 0 {
        bm[n / 8] = (1u8 << (n % 8)) - 1;
    }
}
