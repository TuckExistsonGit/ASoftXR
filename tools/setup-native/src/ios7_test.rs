//! `ios7-image` over inputs made here (no file of Apple's): an HFSX volume with what the real one has (decmpfs of both kinds,
//! a hard link, /private/var, a trimmed file, a signed Mach-O, a dyld cache with a patch, many names in one folder), slots, then
//! the set read back with OneiOS's own APFS reader.

use crate::ios7::{self, Args};
use crate::ios7_sign::{self as sign, Content, Src};
use oneios_image::apfs::ApfsTree;
use sha2::{Digest, Sha256};
use std::io::Write;
use std::path::Path;

const BS: usize = 4096;

fn utf16(s: &str) -> Vec<u8> {
    s.encode_utf16().flat_map(|u| u.to_be_bytes()).collect()
}

enum Item<'a> {
    Folder,
    File(&'a [u8]),
    /// inline decmpfs: the attribute, and the resource fork
    Packed(Vec<u8>, Vec<u8>),
    Link(&'a str),
    Hard(u32),
}

struct Hfs {
    /// blocks after the volume header
    data: Vec<u8>,
    first_data: usize,
    catalog: Vec<(u32, Vec<u16>, Vec<u8>)>,
    attrs: Vec<(u32, String, Vec<u8>)>,
    next: u32,
}

impl Hfs {
    fn new() -> Hfs {
        Hfs { data: Vec::new(), first_data: 1, catalog: Vec::new(), attrs: Vec::new(), next: 16 }
    }

    /// (size, start block, blocks)
    fn store(&mut self, bytes: &[u8]) -> (u64, u32, u32) {
        if bytes.is_empty() {
            return (0, 0, 0);
        }
        let start = self.first_data + self.data.len() / BS;
        self.data.extend_from_slice(bytes);
        self.data.resize(self.data.len().next_multiple_of(BS), 0);
        (bytes.len() as u64, start as u32, bytes.len().div_ceil(BS) as u32)
    }

    fn fork(&mut self, bytes: &[u8]) -> [u8; 80] {
        let (size, start, n) = self.store(bytes);
        let mut f = [0u8; 80];
        f[..8].copy_from_slice(&size.to_be_bytes());
        f[12..16].copy_from_slice(&n.to_be_bytes());
        f[16..20].copy_from_slice(&start.to_be_bytes());
        f[20..24].copy_from_slice(&n.to_be_bytes());
        f
    }

    fn add(&mut self, parent: u32, name: &str, mode: u16, owner: u32, item: Item) -> u32 {
        let id = self.next;
        self.next += 1;
        let folder = matches!(item, Item::Folder);
        let mut r = vec![0u8; if folder { 88 } else { 248 }];
        r[..2].copy_from_slice(&(if folder { 1u16 } else { 2 }).to_be_bytes());
        r[8..12].copy_from_slice(&id.to_be_bytes());
        r[32..36].copy_from_slice(&owner.to_be_bytes());
        r[36..40].copy_from_slice(&owner.to_be_bytes());
        match item {
            Item::Folder => r[42..44].copy_from_slice(&(0o040000 | mode).to_be_bytes()),
            Item::File(b) => {
                r[42..44].copy_from_slice(&(0o100000 | mode).to_be_bytes());
                let f = self.fork(b);
                r[88..168].copy_from_slice(&f);
            }
            Item::Packed(attr, rsrc) => {
                r[42..44].copy_from_slice(&(0o100000 | mode).to_be_bytes());
                let f = self.fork(&rsrc);
                r[168..248].copy_from_slice(&f);
                self.attrs.push((id, "com.apple.decmpfs".into(), attr));
            }
            Item::Link(t) => {
                r[42..44].copy_from_slice(&(0o120000 | mode).to_be_bytes());
                let f = self.fork(t.as_bytes());
                r[88..168].copy_from_slice(&f);
            }
            Item::Hard(n) => {
                r[44..48].copy_from_slice(&n.to_be_bytes());
                r[48..56].copy_from_slice(b"hlnkhfs+");
            }
        }
        self.catalog.push((parent, name.encode_utf16().collect(), r));
        id
    }

    /// A tree file: a header node and a chain of leaves.
    fn tree(records: Vec<(Vec<u8>, Vec<u8>)>) -> Vec<u8> {
        let mut leaves: Vec<Vec<Vec<u8>>> = vec![Vec::new()];
        let mut used = 16;
        for (k, d) in records {
            let mut r = (k.len() as u16).to_be_bytes().to_vec();
            r.extend(k);
            r.extend(d);
            r.resize(r.len().next_multiple_of(2), 0);
            if used + r.len() + 2 > BS {
                leaves.push(Vec::new());
                used = 16;
            }
            used += r.len() + 2;
            leaves.last_mut().unwrap().push(r);
        }
        let mut out = vec![0u8; BS];
        out[8] = 1;
        out[24..28].copy_from_slice(&1u32.to_be_bytes());
        out[32..34].copy_from_slice(&(BS as u16).to_be_bytes());
        for (i, leaf) in leaves.iter().enumerate() {
            let mut n = vec![0u8; BS];
            let next = if i + 1 < leaves.len() { i as u32 + 2 } else { 0 };
            n[..4].copy_from_slice(&next.to_be_bytes());
            n[8] = 0xff;
            n[10..12].copy_from_slice(&(leaf.len() as u16).to_be_bytes());
            let mut at = 14;
            for (r, rec) in leaf.iter().enumerate() {
                n[BS - 2 * (r + 1)..BS - 2 * r].copy_from_slice(&(at as u16).to_be_bytes());
                n[at..at + rec.len()].copy_from_slice(rec);
                at += rec.len();
            }
            n[BS - 2 * (leaf.len() + 1)..BS - 2 * leaf.len()].copy_from_slice(&(at as u16).to_be_bytes());
            out.extend(n);
        }
        out
    }

    fn write(mut self, path: &Path) {
        self.catalog.sort_by(|a, b| (a.0, &a.1).cmp(&(b.0, &b.1)));
        self.attrs.sort();
        let cat = self
            .catalog
            .iter()
            .map(|(parent, name, r)| {
                let mut k = parent.to_be_bytes().to_vec();
                k.extend((name.len() as u16).to_be_bytes());
                k.extend(name.iter().flat_map(|u| u.to_be_bytes()));
                (k, r.clone())
            })
            .collect();
        let att = self
            .attrs
            .iter()
            .map(|(id, name, v)| {
                let mut k = vec![0, 0];
                k.extend(id.to_be_bytes());
                k.extend(0u32.to_be_bytes());
                k.extend((name.encode_utf16().count() as u16).to_be_bytes());
                k.extend(utf16(name));
                let mut d = 0x10u32.to_be_bytes().to_vec();
                d.extend([0; 8]);
                d.extend((v.len() as u32).to_be_bytes());
                d.extend(v);
                (k, d)
            })
            .collect();
        let cat = Self::tree(cat);
        let att = Self::tree(att);
        let cat_fork = self.fork(&cat);
        let att_fork = self.fork(&att);
        let mut img = vec![0u8; BS];
        img[1024..1026].copy_from_slice(b"HX");
        img[1024 + 40..1024 + 44].copy_from_slice(&(BS as u32).to_be_bytes());
        img[1024 + 272..1024 + 352].copy_from_slice(&cat_fork);
        img[1024 + 352..1024 + 432].copy_from_slice(&att_fork);
        img.extend(&self.data);
        std::fs::write(path, img).unwrap();
    }
}

/// An old-style signature: a CodeDirectory (only its flags and identifier matter) and XML entitlements.
fn old_signature(ident: &str) -> Vec<u8> {
    let mut cd = vec![0u8; 44];
    cd[..4].copy_from_slice(&0xfade_0c02u32.to_be_bytes());
    cd[20..24].copy_from_slice(&44u32.to_be_bytes());
    cd.extend(ident.as_bytes());
    cd.push(0);
    let n = cd.len() as u32;
    cd[4..8].copy_from_slice(&n.to_be_bytes());
    let xml = b"<?xml version=\"1.0\"?><plist version=\"1.0\"><dict><key>b</key><true/><key>a</key><array><string>x</string></array></dict></plist>";
    let mut ent = 0xfade_7171u32.to_be_bytes().to_vec();
    ent.extend((8 + xml.len() as u32).to_be_bytes());
    ent.extend(xml);
    let head = 12 + 16;
    let mut sb = 0xfade_0cc0u32.to_be_bytes().to_vec();
    for v in [(head + cd.len() + ent.len()) as u32, 2, 0, head as u32, 5, (head + cd.len()) as u32] {
        sb.extend(v.to_be_bytes());
    }
    sb.extend(cd);
    sb.extend(ent);
    sb
}

/// A thin arm64 executable: __TEXT, __LINKEDIT with the signature at its end.
fn macho(len: usize, fill: u8) -> Vec<u8> {
    let sig = old_signature("com.example.test");
    let dataoff = len;
    let mut m = vec![fill; len];
    let cmds = 72 + 72 + 16u32;
    let mut h = Vec::new();
    for v in [0xfeed_facfu32, 0x0100_000c, 0, 2, 3, cmds, 0, 0] {
        h.extend(v.to_le_bytes());
    }
    let seg = |name: &str, off: u64, size: u64| {
        let mut s = 0x19u32.to_le_bytes().to_vec();
        s.extend(72u32.to_le_bytes());
        let mut n = name.as_bytes().to_vec();
        n.resize(16, 0);
        s.extend(n);
        for v in [0x1_0000_0000 + off, 0x4000, off, size] {
            s.extend(v.to_le_bytes());
        }
        s.extend([0; 16]);
        s
    };
    h.extend(seg("__TEXT", 0, 0x1000));
    h.extend(seg("__LINKEDIT", 0x1000, (len + sig.len() - 0x1000) as u64));
    for v in [0x1du32, 16, dataoff as u32, sig.len() as u32] {
        h.extend(v.to_le_bytes());
    }
    m[..h.len()].copy_from_slice(&h);
    m.extend(sig);
    m
}

fn fat(thin: &[u8]) -> Vec<u8> {
    let mut f = Vec::new();
    for v in [0xcafe_babeu32, 2, 12, 9, 0x1000, 16, 12, 0x0100_000c, 0, 0x2000, thin.len() as u32, 12] {
        f.extend(v.to_be_bytes());
    }
    f.resize(0x2000, 0);
    f[0x1000..0x1010].fill(0x77);
    f.extend(thin);
    f
}

fn cache(len: usize) -> Vec<u8> {
    let mut c = vec![0x5au8; len];
    c[..16].copy_from_slice(b"dyld_v1   arm64\0");
    c[0x28..0x30].copy_from_slice(&(len as u64).to_le_bytes());
    c[0x30..0x38].fill(0);
    c.extend(old_signature("cache"));
    c
}

/// The signed form of a file held in memory, and its cdhash.
fn signed(data: Vec<u8>, is_cache: bool) -> (Vec<u8>, [u8; 20]) {
    let mut c = Content::plain(Src::Mem(data));
    let plan = if is_cache { sign::plan_cache(&mut c) } else { sign::plan_macho(&mut c) }.unwrap().unwrap();
    let mut out = Vec::new();
    let h = sign::emit(&mut c, Some(&plan), |p| {
        out.extend_from_slice(p);
        Ok(())
    })
    .unwrap();
    (out, h.unwrap())
}

#[test]
fn a_signed_macho_checks_out() {
    let m = macho(0x3000, 9);
    let (out, cdhash) = signed(m.clone(), false);
    // the load command names the new signature, which covers every page before it
    let off = u32::from_le_bytes(out[32 + 144 + 8..][..4].try_into().unwrap()) as usize;
    let size = u32::from_le_bytes(out[32 + 144 + 12..][..4].try_into().unwrap()) as usize;
    assert_eq!((off, off + size, size % 16), (0x3000, out.len(), 0));
    let sb = &out[off..];
    let cd_at = u32::from_be_bytes(sb[16..20].try_into().unwrap()) as usize;
    let cd = &sb[cd_at..][..u32::from_be_bytes(sb[cd_at + 4..][..4].try_into().unwrap()) as usize];
    assert_eq!(&Sha256::digest(cd)[..20], cdhash);
    let hashes = u32::from_be_bytes(cd[16..20].try_into().unwrap()) as usize;
    assert_eq!(u32::from_be_bytes(cd[24..28].try_into().unwrap()), 7); // special slots up to the DER entitlements
    assert_eq!(u32::from_be_bytes(cd[28..32].try_into().unwrap()), 3);
    for (i, page) in out[..off].chunks(4096).enumerate() {
        assert_eq!(&cd[hashes + 32 * i..][..32], Sha256::digest(page).as_slice(), "page {i}");
    }
    // a fat file gives the same as its arm64 slice
    assert_eq!(signed(fat(&m), false).0, out);
    let (c, _) = signed(cache(0x9000), true);
    assert_eq!(c.len() % 16384, 0);
    assert_eq!(&c[..0x9000], &cache(0x9000)[..0x9000]);
}

#[test]
fn a_program_gets_entitlements_on_top_of_its_own() {
    let blob = |x: &str| [&0xfade_7171u32.to_be_bytes()[..], &(8 + x.len() as u32).to_be_bytes(), x.as_bytes()].concat();
    let more = "<key>seatbelt-profiles</key><array><string>backboardd</string></array>";
    let own = blob("<plist version=\"1.0\"><dict><key>a</key><dict><key>b</key><true/></dict></dict></plist>");
    for (given, n) in [(None, 1), (Some(blob("<plist version=\"1.0\"><dict/></plist>")), 1), (Some(own), 2)] {
        let out = sign::with_entitlements(given.as_deref(), more).unwrap();
        assert_eq!(u32::from_be_bytes(out[4..8].try_into().unwrap()) as usize, out.len());
        let crate::plist::P::Dict(d) = crate::plist::parse_xml(&out[8..]).unwrap() else { panic!() };
        assert_eq!(d.len(), n);
        assert!(d.iter().any(|(k, _)| k == "seatbelt-profiles"));
        assert!(sign::der_entitlements(&out).is_some());
        assert!(sign::with_entitlements(Some(&out), more).is_err()); // twice
    }
}

#[test]
fn a_program_is_signed_without_a_key() {
    let blob = |x: &str| [&0xfade_7171u32.to_be_bytes()[..], &(8 + x.len() as u32).to_be_bytes(), x.as_bytes()].concat();
    let k = |s: &str| vec![s.to_string()];
    let own = blob("<plist version=\"1.0\"><dict><key>a</key><true/>\n<key>p</key>\n<array>\n<string>x</string></array><key>z</key><string>y</string></dict></plist>");
    for (key, left) in [("p", ["a", "z"]), ("a", ["p", "z"]), ("z", ["a", "p"])] {
        let out = sign::without_entitlements(&own, &k(key)).unwrap();
        let crate::plist::P::Dict(d) = crate::plist::parse_xml(&out[8..]).unwrap() else { panic!() };
        assert_eq!(d.iter().map(|(k, _)| k.to_string()).collect::<Vec<_>>(), left);
        assert_eq!(u32::from_be_bytes(out[4..8].try_into().unwrap()) as usize, out.len());
    }
    assert!(sign::without_entitlements(&own, &k("q")).is_err());
    assert!(sign::has_key(&own, "p") && !sign::has_key(&own, "x") && !sign::has_key(&own, "q"));
}

#[test]
fn the_first_start_is_marked_as_done() {
    let files = crate::ios7::first_start_done();
    let read = |n: &str| {
        let (_, data) = files.iter().find(|f| f.0 == format!("mobile/Library/Preferences/{n}.plist")).unwrap();
        crate::plist::parse(data).unwrap()
    };
    let is = |p: &crate::plist::P, k: &str, want: &crate::plist::P| matches!(p, crate::plist::P::Dict(d) if d.iter().any(|(n, v)| n == k && v == want));
    assert!(is(&read("com.apple.migration"), "LastSystemVersion", &crate::plist::P::Str("11D257".into())));
    assert!(is(&read("com.apple.accountsd"), "LastMigrationSystemVersion", &crate::plist::P::Str("11D257".into())));
    for k in ["ForceNoBuddy", "SetupDone", "SetupFinishedAllSteps"] {
        assert!(is(&read("com.apple.purplebuddy"), k, &crate::plist::P::Bool(true)));
    }
}

#[test]
fn the_set_of_a_synthetic_volume_reads_back() {
    let dir = std::env::temp_dir().join(format!("asoft-ios7-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    std::fs::create_dir_all(dir.join("slots")).unwrap();

    let dyld = macho(0x2400, 3);
    let dsc = cache(5 * 1024 * 1024 + 4096);
    let app = fat(&macho(0x2000, 4));
    // decmpfs type 3 (zlib, inline) and type 4 (two blocks in the resource fork, one stored)
    let small: Vec<u8> = b"a plist, compressed ".repeat(10);
    let pack = |d: &[u8]| {
        let mut z = flate2::write::ZlibEncoder::new(Vec::new(), flate2::Compression::default());
        z.write_all(d).unwrap();
        z.finish().unwrap()
    };
    let head = |kind: u32, len: usize| {
        let mut a = b"fpmc".to_vec();
        a.extend(kind.to_le_bytes());
        a.extend((len as u64).to_le_bytes());
        a
    };
    let mut attr3 = head(3, small.len());
    attr3.extend(pack(&small));
    let big: Vec<u8> = (0..70_000u32).map(|i| (i / 7) as u8).collect();
    let blocks = [pack(&big[..65536]), [&[0xff][..], &big[65536..]].concat()];
    let mut rsrc = 0x100u32.to_be_bytes().to_vec();
    rsrc.resize(0x104, 0);
    rsrc.extend(2u32.to_le_bytes());
    let mut at = 4 + 8 * blocks.len() as u32;
    for b in &blocks {
        rsrc.extend(at.to_le_bytes());
        rsrc.extend((b.len() as u32).to_le_bytes());
        at += b.len() as u32;
    }
    for b in &blocks {
        rsrc.extend(b);
    }

    let mut h = Hfs::new();
    let private = h.add(2, "private", 0o755, 0, Item::Folder);
    let etc = h.add(private, "etc", 0o755, 0, Item::Folder);
    h.add(etc, "fstab", 0o644, 0, Item::File(b"/dev/disk0s1s1 / hfs ro 0 1\n"));
    let var = h.add(private, "var", 0o755, 0, Item::Folder);
    let mobile = h.add(var, "mobile", 0o755, 501, Item::Folder);
    let pref = h.add(mobile, "Préférences.plist", 0o600, 501, Item::File(b"prefs"));
    h.attrs.push((pref, "com.apple.x".into(), vec![1, 2, 3]));
    h.add(mobile, "link", 0o755, 501, Item::Link("../x"));
    let usr = h.add(2, "usr", 0o755, 0, Item::Folder);
    let lib = h.add(usr, "lib", 0o755, 0, Item::Folder);
    h.add(lib, "dyld", 0o755, 0, Item::File(&dyld));
    h.add(lib, "empty", 0o644, 0, Item::File(b""));
    h.add(lib, "small.plist", 0o644, 0, Item::Packed(attr3, Vec::new()));
    h.add(lib, "big.bin", 0o644, 0, Item::Packed(head(4, big.len()), rsrc));
    let many = h.add(lib, "many", 0o755, 0, Item::Folder);
    for i in 0..1500 {
        h.add(many, &format!("name number {i:05}"), 0o644, 0, Item::File(format!("{i}").as_bytes()));
    }
    let sys = h.add(2, "System", 0o755, 0, Item::Folder);
    let library = h.add(sys, "Library", 0o755, 0, Item::Folder);
    let caches = h.add(library, "Caches", 0o755, 0, Item::Folder);
    let dyldc = h.add(caches, "com.apple.dyld", 0o755, 0, Item::Folder);
    h.add(dyldc, "dyld_shared_cache_arm64", 0o644, 0, Item::File(&dsc));
    let ling = h.add(library, "LinguisticData", 0o755, 0, Item::Folder);
    h.add(ling, "dropped", 0o644, 0, Item::File(b"trimmed"));
    let hidden = h.add(2, "\0\0\0\0HFS+ Private Data", 0o555, 0, Item::Folder);
    h.add(hidden, "iNode77", 0o755, 0, Item::File(&app));
    h.add(lib, "one", 0o644, 0, Item::Hard(77));
    h.add(lib, "two", 0o644, 0, Item::Hard(77));
    h.write(&dir.join("root.hfsx"));

    let slot = macho(0x2000, 8);
    std::fs::write(dir.join("slots/slot8"), &slot).unwrap();
    // a patch in the cache, one in the executable
    let patches = format!(
        "{{\"files\": {{\"System/Library/Caches/com.apple.dyld/dyld_shared_cache_arm64\": {{\"runs\": [[{}, \"5a5a5a5a\", \"01020304\", \"across a piece\"]]}}, \"usr/lib/dyld\": {{\"runs\": [[8192, \"03\", \"aa\", \"one byte\"]]}}}}}}",
        4 * 1024 * 1024 - 2
    );
    std::fs::write(dir.join("patches.json"), patches).unwrap();
    let args = Args {
        root: dir.join("root.hfsx"),
        patches: dir.join("patches.json"),
        slots: dir.join("slots"),
        out: dir.join("set"),
        volume_uuid: "0F0E0D0C-0B0A-4908-8706-050403020100".into(),
        set_id: "test".into(),
        kit_sha256: Some("a".repeat(64)),
        rules: None,
        cdhashes: Some(dir.join("cdhashes.txt")),
    };
    ios7::run(&args).unwrap();

    let os = dir.join("set/os.img");
    let tree = ApfsTree::open_volume(os.to_str().unwrap(), 0, false).map_err(|e| e.to_string()).unwrap();
    let read = |path: &str| -> Vec<u8> {
        let id = tree.find(path).map_err(|e| e.to_string()).unwrap().unwrap_or_else(|| panic!("no {path}"));
        let mut out = Vec::new();
        tree.write_file(id, &mut out).map_err(|e| e.to_string()).unwrap();
        out
    };
    let found = |path: &str| tree.find(path).map_err(|e| e.to_string()).unwrap().is_some();
    let mut patched = dsc.clone();
    patched[4 * 1024 * 1024 - 2..][..4].copy_from_slice(&[1, 2, 3, 4]);
    let (dsc_signed, dsc_hash) = signed(patched, true);
    let mut patched = dyld.clone();
    patched[8192] = 0xaa;
    let (dyld_signed, dyld_hash) = signed(patched, false);
    let (app_signed, app_hash) = signed(app.clone(), false);
    let (slot_signed, slot_hash) = signed(slot, false);
    assert_eq!(read("System/Library/Caches/com.apple.dyld/dyld_shared_cache_arm64"), dsc_signed);
    assert_eq!(read("usr/lib/dyld"), dyld_signed);
    assert_eq!(read("usr/lib/one"), app_signed);
    assert_eq!(read("usr/lib/two"), app_signed);
    assert_eq!(read("usr/lib/small.plist"), small);
    assert_eq!(read("usr/lib/big.bin"), big);
    assert_eq!(read("usr/lib/empty"), b"");
    assert_eq!(read("usr/lib/many/name number 01499"), b"1499");
    assert!(read("private/etc/fstab").starts_with(b"# iOS 7"));
    let s8 = read("usr/lib/asoft7/slot8");
    assert_eq!(s8.len(), 1 << 20);
    assert_eq!(&s8[..slot_signed.len()], slot_signed);
    assert!(s8[slot_signed.len().next_multiple_of(4096)..].starts_with(b"asoft7 slot 8 block "));
    assert!(read("usr/lib/asoft7/slot9")[4096..].starts_with(b"asoft7 slot 9 block        1 ."));
    assert!(found("private/var") && !found("private/var/mobile"));
    assert!(!found("System/Library/LinguisticData/dropped") && found("System/Library/LinguisticData"));
    assert!(found("System/Library/Frameworks/OpenGLES.framework/GLEngine.bundle/GLAsoft7"));

    let lines = std::fs::read_to_string(dir.join("cdhashes.txt")).unwrap();
    let hex = |h: [u8; 20]| h.iter().map(|b| format!("{b:02x}")).collect::<String>();
    let want = format!(
        "{} 2 /System/Library/Caches/com.apple.dyld/dyld_shared_cache_arm64\n{} 2 /usr/lib/dyld\n{a} 2 /usr/lib/one\n{a} 2 /usr/lib/two\n{} 2 /usr/lib/asoft7/slot8\n",
        hex(dsc_hash),
        hex(dyld_hash),
        hex(slot_hash),
        a = hex(app_hash)
    );
    assert_eq!(lines, want);

    let tar = std::fs::read(dir.join("set/data.seed")).unwrap();
    // the three of the volume, and the three of first_start_done
    for (name, data) in crate::ios7::first_start_done() {
        let at = tar.windows(name.len()).position(|w| w == name.as_bytes()).unwrap();
        assert_eq!(&tar[at + 512..][..data.len()], &data[..], "{name}");
    }
    assert_eq!((tar.len() % 10240, &tar[..7]), (0, &b"mobile/"[..]));
    assert!(tar.windows(29).any(|w| w == b"LIBARCHIVE.xattr.com.apple.x="));
    let manifest = std::fs::read_to_string(dir.join("set/manifest.json")).unwrap();
    assert!(manifest.contains("\"uuid\": \"0F0E0D0C-0B0A-4908-8706-050403020100\"") && manifest.contains("\"entries\": 6"));
    assert!(manifest.contains("\"role\": \"data-container\"") && !dir.join("set/data.container.new").exists());
    oneios_image::apfs::apfs_info(os.to_str().unwrap()).map_err(|e| e.to_string()).unwrap();

    // another kit: the cache's patch gone, dyld's another one, one for the fat program (thin in the set by now), other entitlements,
    // another slot file. The update of the set is the set made fresh with it, file for file, and the set it read is untouched.
    std::fs::create_dir_all(dir.join("slots2")).unwrap();
    std::fs::write(dir.join("slots2/slot0"), macho(0x3000, 9)).unwrap();
    std::fs::write(
        dir.join("patches2.json"),
        r#"{"files": {"usr/lib/dyld": {"runs": [[8193, "0303", "bbcc", "two bytes"]]}, "usr/lib/one": {"runs": [[8191, "04", "ee", "thin"]]},
            "usr/lib/big.bin": {"runs": [[7, "0101", "0909", "not a program"]]}}, "entitlements": {"usr/lib/two": "<key>k</key><true/>"}}"#,
    )
    .unwrap();
    let names = ["os.img", "os.img.hashes", "os.img.undo", "data.container", "trust/static.trustcache", "overlay/userland/xnuhost.conf", "manifest.json"];
    let all = |d: &str| names.map(|n| std::fs::read(dir.join(d).join(n)).unwrap());
    let before = all("set");
    let again = |set: &str, kit: &str, out: &str| {
        ios7::update(&ios7::UpdateArgs {
            set: dir.join(set),
            patches: dir.join(format!("patches{kit}.json")),
            slots: dir.join(format!("slots{kit}")),
            out: dir.join(out),
            volume_uuid: args.volume_uuid.clone(),
            set_id: "test".into(),
            kit_sha256: Some(if kit.is_empty() { "a" } else { "b" }.repeat(64)),
            rules: None,
        })
    };
    let fresh = Args {
        patches: dir.join("patches2.json"),
        slots: dir.join("slots2"),
        out: dir.join("fresh"),
        kit_sha256: Some("b".repeat(64)),
        root: args.root.clone(),
        volume_uuid: args.volume_uuid.clone(),
        set_id: "test".into(),
        rules: None,
        cdhashes: None,
    };
    ios7::run(&fresh).unwrap();
    again("set", "2", "new").unwrap();
    assert!(!dir.join("new/data.seed").exists());
    let same = |a: &str, b: &str| all(a).iter().zip(all(b)).zip(names).filter(|((x, y), _)| *x != y).map(|(_, n)| n).collect::<Vec<_>>();
    assert_eq!(same("new", "fresh"), [""; 0]);
    assert_eq!(all("set"), before);
    assert_ne!(all("set")[0], all("new")[0]);
    // and back again: nothing is lost by an update
    std::fs::copy(dir.join("set/data.seed"), dir.join("new/data.seed")).unwrap();
    again("new", "", "back").unwrap();
    assert_eq!(same("back", "set"), [""; 0]);
    // an os.img that is not the undo file's
    let mut bad = std::fs::read(dir.join("new/os.img")).unwrap();
    bad[62 * 4096] ^= 1;
    std::fs::write(dir.join("new/os.img"), bad).unwrap();
    assert!(again("new", "", "none").unwrap_err().contains("not the one"));
    assert!(!dir.join("none").exists());
    std::fs::remove_dir_all(dir).unwrap();
}
