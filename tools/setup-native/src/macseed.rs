//! setup/phone/mac/setup_seed.py in Rust, byte for byte: a macOS Data seed that skips the first-boot setup, made from the plain seed
//! of the image set for one local account (the file the app writes: name, full name, guid, salt, iterations, entropy, kcpassword).
//!
//! Members that are not changed are copied as they are (their pax headers and xattrs untouched), changed and new members come after
//! them, as Python's tarfile writes them (oneios-common's pytar), and the property lists as plistlib writes them (plist.rs). The
//! output's SHA-256 is taken while it is written. The refusals are setup_seed.py's: a plain reason that holds no value of the file,
//! and its exit code (2 = the file is not of this form, 3 = the name is one the template or macOS has).

use crate::plist::{self, P};
use oneios_common::pyjson::{self, Value};
use oneios_common::pytar::{self, TarInfo};
use sha2::{Digest, Sha256};
use std::collections::{HashMap, HashSet};
use std::fs::File;
use std::io::{Read, Seek, SeekFrom, Write};
use std::path::Path;

pub const DEFAULT_EPOCH: i64 = 1791936000;
const DSLOCAL: &str = "private/var/db/dslocal/nodes/Default";
const SKIP_ITEMS: [&str; 28] = [
    "Accessibility", "AdditionalPrivacySettings", "Appearance", "AppleID", "AppStore", "Biometric", "Diagnostics", "DisplayTone",
    "EnableLockdownMode", "FileVault", "iCloudDiagnostics", "iCloudStorage", "Intelligence", "Location", "OSShowcase", "Privacy", "Restore",
    "Safety", "ScreenTime", "Siri", "SoftwareUpdate", "TermsOfAddress", "TextSize", "TOS", "TouchIDPrompt", "UnlockWithWatch", "Wallpaper",
    "Welcome",
];
const TEMPLATE: &str = "Library/User Template/Non_localized/Library";
const WALLPAPER_MIGRATIONS: i128 = 10;
const RESERVED: [&str; 9] = ["root", "daemon", "nobody", "guest", "admin", "staff", "wheel", "shared", "everyone"];

/// A refusal: a plain reason and the exit code.
#[derive(Debug)]
pub struct Refusal {
    pub why: String,
    pub code: i32,
}

fn refuse<T>(why: &str, code: i32) -> Result<T, Refusal> {
    Err(Refusal { why: why.to_string(), code })
}

#[derive(Debug)]
pub struct Account {
    pub name: String,
    pub realname: String,
    pub guid: String,
    pub iterations: i128,
    pub salt: Vec<u8>,
    pub entropy: Vec<u8>,
    pub kcpassword: Option<Vec<u8>>,
    pub wallpaper: Option<String>,
    /// "reopenWindows": false (the only value): the new Mac does not reopen the last session's windows at login
    pub no_reopen: bool,
}

fn hexbytes(v: Option<&Value>, what: &str, size: Option<usize>, multiple: Option<usize>) -> Result<Vec<u8>, Refusal> {
    let s = match v.and_then(Value::as_str) {
        Some(s) if !s.is_empty() && s.len() % 2 == 0 && s.bytes().all(|c| c.is_ascii_hexdigit()) => s,
        _ => return refuse(&format!("account file: {what} is not hex"), 2),
    };
    let b: Vec<u8> = (0..s.len() / 2).map(|i| u8::from_str_radix(&s[2 * i..2 * i + 2], 16).unwrap()).collect();
    if size.map_or(false, |n| b.len() != n) || multiple.map_or(false, |m| b.len() % m != 0) {
        return refuse(&format!("account file: {what} has the wrong length"), 2);
    }
    Ok(b)
}

/// `[a-z_][a-z0-9_-]{0,30}` as a full match.
fn short_name(n: &str) -> bool {
    let b = n.as_bytes();
    !b.is_empty()
        && b.len() <= 31
        && (b[0].is_ascii_lowercase() || b[0] == b'_')
        && b[1..].iter().all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || *c == b'_' || *c == b'-')
}

/// `[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}`.
fn upper_uuid(g: &str) -> bool {
    let parts: Vec<&str> = g.split('-').collect();
    let want = [8usize, 4, 4, 4, 12];
    parts.len() == 5
        && parts.iter().zip(want).all(|(p, n)| p.len() == n && p.bytes().all(|c| c.is_ascii_digit() || (b'A'..=b'F').contains(&c)))
}

/// The account file, checked strictly (setup_seed.py's read_account).
pub fn read_account(path: &Path) -> Result<Account, Refusal> {
    let a = match pyjson::load(path) {
        Ok(v) => v,
        Err(_) => return refuse("account file: cannot be read as JSON", 2),
    };
    let Some(items) = a.as_dict() else {
        return refuse("account file: the keys are not the ones of format 1", 2);
    };
    let mut keys: Vec<&str> = items.iter().map(|(k, _)| k.as_str()).filter(|k| *k != "wallpaper" && *k != "reopenWindows").collect();
    keys.sort_unstable();
    let mut want = vec!["format", "name", "realname", "guid", "salt", "iterations", "entropy", "kcpassword"];
    want.sort_unstable();
    if keys != want {
        return refuse("account file: the keys are not the ones of format 1", 2);
    }
    if a.get("format").and_then(Value::as_int) != Some(1) {
        return refuse("account file: format is not 1", 2);
    }
    let name = match a.get("name").and_then(Value::as_str) {
        Some(n) if short_name(n) => n.to_string(),
        _ => return refuse("account file: the name is not a short lower-case name", 2),
    };
    if name.starts_with('_') || RESERVED.contains(&name.as_str()) || name == "localaccounts" {
        return refuse("account file: the name is one macOS keeps", 3);
    }
    let real = match a.get("realname").and_then(Value::as_str) {
        Some(r) => {
            let n = r.chars().count();
            if n < 1 || n > 255 || r.chars().any(|c| (c as u32) < 32 || (127..160).contains(&(c as u32))) {
                return refuse("account file: the full name is not 1 to 255 characters without control characters", 2);
            }
            r.to_string()
        }
        None => return refuse("account file: the full name is not 1 to 255 characters without control characters", 2),
    };
    let guid = match a.get("guid").and_then(Value::as_str) {
        Some(g) if upper_uuid(g) => g.to_string(),
        _ => return refuse("account file: guid is not an upper-case UUID", 2),
    };
    let it = match a.get("iterations") {
        Some(Value::Int(i)) if (1000..=10_000_000).contains(i) => *i,
        _ => return refuse("account file: iterations is not a whole number from 1000 to 10000000", 2),
    };
    let kc = a.get("kcpassword");
    let paper = a.get("wallpaper");
    let wallpaper = match paper {
        None => None,
        Some(Value::Str(s)) if s == "sequoia" => Some(s.clone()),
        Some(_) => return refuse("account file: wallpaper is not one this script knows", 2),
    };
    let no_reopen = match a.get("reopenWindows") {
        None => false,
        Some(Value::Bool(false)) => true,
        Some(_) => return refuse("account file: reopenWindows is not false", 2),
    };
    let salt = hexbytes(a.get("salt"), "salt", Some(32), None)?;
    let entropy = hexbytes(a.get("entropy"), "entropy", Some(128), None)?;
    let kcpassword = match kc {
        Some(Value::Null) => None,
        other => Some(hexbytes(other, "kcpassword", None, Some(12))?),
    };
    Ok(Account { name, realname: real, guid, iterations: it, salt, entropy, kcpassword, wallpaper, no_reopen })
}

// ---------------------------------------------------------------------------------------------------- reading the plain seed

#[derive(Debug, Clone)]
pub struct Member {
    pub name: String,
    /// Where the member's first header (its pax header when it has one) starts.
    pub offset: u64,
    pub data: u64,
    pub size: u64,
    pub reg: bool,
    pub dir: bool,
}

fn octal(field: &[u8]) -> u64 {
    let s: Vec<u8> = field.iter().copied().take_while(|b| *b != 0).filter(|b| *b != b' ').collect();
    u64::from_str_radix(std::str::from_utf8(&s).unwrap_or("0"), 8).unwrap_or(0)
}

fn cstr(field: &[u8]) -> String {
    let end = field.iter().position(|b| *b == 0).unwrap_or(field.len());
    String::from_utf8_lossy(&field[..end]).into_owned()
}

/// The pax records of an extended header ("LENGTH KEY=VALUE\n").
fn pax_records(data: &[u8]) -> Vec<(String, Vec<u8>)> {
    let mut out = Vec::new();
    let mut at = 0;
    while at < data.len() {
        let Some(sp) = data[at..].iter().position(|b| *b == b' ') else { break };
        let Ok(len) = std::str::from_utf8(&data[at..at + sp]).unwrap_or("").parse::<usize>() else { break };
        if len == 0 || at + len > data.len() {
            break;
        }
        let rec = &data[at + sp + 1..at + len - 1];
        if let Some(eq) = rec.iter().position(|b| *b == b'=') {
            out.push((String::from_utf8_lossy(&rec[..eq]).into_owned(), rec[eq + 1..].to_vec()));
        }
        at += len;
    }
    out
}

/// `TarFile.getmembers()` of a tar made by Python's tarfile (or by pytar): every member with the place of its first header and of its
/// data. Reads the headers only (the data is skipped), through @f.
pub fn scan(f: &mut File) -> Result<Vec<Member>, String> {
    let len = f.metadata().map_err(|e| e.to_string())?.len();
    let mut out = Vec::new();
    let mut at = 0u64;
    let mut head = [0u8; 512];
    let mut pending: Option<(u64, Vec<(String, Vec<u8>)>)> = None;
    while at + 512 <= len {
        f.seek(SeekFrom::Start(at)).map_err(|e| e.to_string())?;
        f.read_exact(&mut head).map_err(|e| e.to_string())?;
        if head.iter().all(|b| *b == 0) {
            break;
        }
        let size = octal(&head[124..136]);
        let kind = head[156];
        let padded = size.div_ceil(512) * 512;
        match kind {
            b'x' | b'g' => {
                let mut data = vec![0u8; size as usize];
                f.read_exact(&mut data).map_err(|e| e.to_string())?;
                if kind == b'x' {
                    let first = pending.take().map(|p| p.0).unwrap_or(at);
                    pending = Some((first, pax_records(&data)));
                }
                at += 512 + padded;
            }
            _ => {
                let mut name = cstr(&head[0..100]);
                if &head[257..262] == b"ustar" {
                    let prefix = cstr(&head[345..500]);
                    if !prefix.is_empty() {
                        name = format!("{prefix}/{name}");
                    }
                }
                let (first, recs) = pending.take().unwrap_or((at, Vec::new()));
                let mut size = size;
                for (k, v) in &recs {
                    match k.as_str() {
                        "path" => name = String::from_utf8_lossy(v).into_owned(),
                        "size" => size = String::from_utf8_lossy(v).parse().unwrap_or(size),
                        _ => {}
                    }
                }
                let dir = kind == b'5';
                if dir {
                    name = name.trim_end_matches('/').to_string();
                }
                let reg = kind == b'0' || kind == 0;
                out.push(Member { name, offset: first, data: at + 512, size: if reg { size } else { 0 }, reg, dir });
                at += 512 + if reg { size.div_ceil(512) * 512 } else { 0 };
            }
        }
    }
    Ok(out)
}

fn read_member(f: &mut File, m: &Member) -> Result<Vec<u8>, String> {
    f.seek(SeekFrom::Start(m.data)).map_err(|e| e.to_string())?;
    let mut b = vec![0u8; m.size as usize];
    f.read_exact(&mut b).map_err(|e| e.to_string())?;
    Ok(b)
}

/// Every user and group name the template's dslocal has: file names and the records' own names.
fn template_names(f: &mut File, members: &[Member]) -> Result<HashSet<String>, String> {
    let mut names = HashSet::new();
    for m in members {
        for kind in ["users", "groups"] {
            let prefix = format!("{DSLOCAL}/{kind}/");
            if m.name.starts_with(&prefix) && m.name.ends_with(".plist") && m.reg {
                names.insert(m.name[prefix.len()..m.name.len() - ".plist".len()].to_string());
                let Ok(rec) = plist::parse_binary(&read_member(f, m)?) else { continue };
                if let Some(P::Array(list)) = rec.get("name") {
                    for n in list {
                        // str(n) of each: the strings, as the records hold them
                        if let P::Str(s) = n {
                            names.insert(s.clone());
                        }
                    }
                }
            }
        }
    }
    Ok(names)
}

// ---------------------------------------------------------------------------------------------------- what is added

struct NewFile {
    path: String,
    /// None: a folder.
    data: Option<Vec<u8>>,
    mode: i128,
}

fn put(files: &mut Vec<NewFile>, path: &str, data: Option<Vec<u8>>, mode: i128) {
    match files.iter_mut().find(|f| f.path == path) {
        Some(f) => {
            f.data = data;
            f.mode = mode;
        }
        None => files.push(NewFile { path: path.to_string(), data, mode }),
    }
}

fn linked(provider: &str, when: f64) -> P {
    P::dict(vec![
        ("Type", P::s("linked")),
        (
            "Linked",
            P::dict(vec![
                ("LastSet", P::Date(when)),
                ("LastUse", P::Date(when)),
                (
                    "Content",
                    P::dict(vec![
                        (
                            "Choices",
                            P::Array(vec![P::dict(vec![("Provider", P::s(provider)), ("Files", P::Array(vec![])), ("Configuration", P::Data(vec![]))])]),
                        ),
                        ("Shuffle", P::s("$null")),
                        ("EncodedOptionValues", P::s("$null")),
                    ]),
                ),
            ]),
        ),
    ])
}

fn wallpaper_files(files: &mut Vec<NewFile>, provider: &str, epoch: i64) {
    // naive datetime of the epoch minus datetime(2001, 1, 1), in seconds
    let when = (epoch - 978_307_200) as f64;
    let support = format!("{TEMPLATE}/Application Support");
    put(files, &support, None, 0o755);
    put(files, &format!("{support}/com.apple.wallpaper"), None, 0o755);
    put(files, &format!("{support}/com.apple.wallpaper/Store"), None, 0o755);
    let index = P::dict(vec![
        ("AllSpacesAndDisplays", linked(provider, when)),
        ("SystemDefault", linked(provider, when)),
        ("Spaces", P::dict(vec![])),
        ("Displays", P::dict(vec![])),
    ]);
    put(files, &format!("{support}/com.apple.wallpaper/Store/Index.plist"), Some(plist::dumps_binary(&index)), 0o644);
    let prefs = P::dict(vec![("StoreIndexMigrationVersion", P::Int(WALLPAPER_MIGRATIONS)), ("SonomaFirstRunMigrationPerformed", P::Bool(true))]);
    put(files, &format!("{TEMPLATE}/Preferences/com.apple.wallpaper.plist"), Some(plist::dumps_binary(&prefs)), 0o644);
}

fn new_files(f: &mut File, members: &[Member], acct: &Account, epoch: i64) -> Result<Vec<NewFile>, Refusal> {
    let (name, guid) = (acct.name.as_str(), acct.guid.as_str());
    let shadow = plist::dumps_binary(&P::dict(vec![(
        "SALTED-SHA512-PBKDF2",
        P::dict(vec![("entropy", P::Data(acct.entropy.clone())), ("iterations", P::Int(acct.iterations)), ("salt", P::Data(acct.salt.clone()))]),
    )]));
    let one = |v: &str| P::Array(vec![P::s(v)]);
    let user = plist::dumps_binary(&P::dict(vec![
        ("name", one(name)),
        ("realname", one(&acct.realname)),
        ("uid", one("501")),
        ("gid", one("20")),
        ("home", one(&format!("/Users/{name}"))),
        ("shell", one("/bin/zsh")),
        ("generateduid", one(guid)),
        ("passwd", one("********")),
        ("authentication_authority", one(";ShadowHash;HASHLIST:<SALTED-SHA512-PBKDF2>")),
        ("ShadowHashData", P::Array(vec![P::Data(shadow)])),
        ("_writers_passwd", one(name)),
        ("_writers_realname", one(name)),
        ("_writers_hint", one(name)),
    ]));
    let mut files: Vec<NewFile> = Vec::new();
    let by_name: HashMap<&str, &Member> = members.iter().map(|m| (m.name.as_str(), m)).collect();
    for group in ["admin", "staff"] {
        let path = format!("{DSLOCAL}/groups/{group}.plist");
        let m = by_name.get(path.as_str()).ok_or_else(|| Refusal { why: format!("the template has no {path}"), code: 4 })?;
        let data = read_member(f, m).map_err(|e| Refusal { why: e, code: 4 })?;
        let mut record = plist::parse_binary(&data).map_err(|e| Refusal { why: format!("{path}: {e}"), code: 4 })?;
        let strs = |key: &str, rec: &P| -> Vec<String> {
            match rec.get(key) {
                Some(P::Array(a)) => a.iter().filter_map(|x| if let P::Str(s) = x { Some(s.clone()) } else { None }).collect(),
                _ => Vec::new(),
            }
        };
        let mut users: Vec<P> = strs("users", &record).into_iter().filter(|u| u != name).map(P::Str).collect();
        users.push(P::s(name));
        let mut gm: Vec<P> = strs("groupmembers", &record).into_iter().filter(|g| g != guid).map(P::Str).collect();
        gm.push(P::s(guid));
        record.set("users", P::Array(users));
        record.set("groupmembers", P::Array(gm));
        put(&mut files, &path, Some(plist::dumps_binary(&record)), 0o600);
    }
    put(&mut files, &format!("{DSLOCAL}/users/{name}.plist"), Some(user), 0o600);
    put(&mut files, "private/var/db/.AppleSetupDone", Some(Vec::new()), 0o444);
    put(&mut files, "Library/Managed Preferences", None, 0o755);
    let xml = |p: &P| plist::dumps_xml(p).map_err(|e| Refusal { why: e, code: 4 });
    put(
        &mut files,
        "Library/Managed Preferences/com.apple.SetupAssistant.managed.plist",
        Some(xml(&P::dict(vec![("SkipSetupItems", P::Array(SKIP_ITEMS.iter().map(|s| P::s(s)).collect()))]))?),
        0o644,
    );
    put(
        &mut files,
        "Library/Preferences/com.apple.keyboardtype.plist",
        Some(xml(&P::dict(vec![("keyboardtype", P::dict(vec![("4178-6900-0", P::Int(40))]))]))?),
        0o644,
    );
    let home = format!("/Users/{name}");
    // the home is made at the first boot, before loginwindow logs in: without it the auto-login shows Setup Assistant
    // "Reopen windows when logging in": loginwindow keeps the box in TALLogoutSavesState of the user's ByHost preferences, named after
    // IOPlatformUUID, which is only known on the Mac: the job writes it (setup_seed.py of e6a836a, the same text)
    let no_reopen = if acct.no_reopen {
        let pref = format!("{home}/Library/Preferences");
        format!(
            "mkdir -p {pref}/ByHost; U=$(/usr/sbin/ioreg -rd1 -c IOPlatformExpertDevice | sed -n 's/.*\"IOPlatformUUID\" = \"\\([^\"]*\\)\".*/\\1/p'); for f in {pref}/com.apple.loginwindow.plist ${{U:+{pref}/ByHost/com.apple.loginwindow.$U.plist}}; do /usr/libexec/PlistBuddy -c 'Add :TALLogoutSavesState bool false' $f; done; "
        )
    } else {
        String::new()
    };
    let cmd = format!(
        "until id {name}; do sleep 5; done; [ -d {home} ] && exit 0; createhomedir -c -u {name} 2>/dev/null; touch {home}/.skipbuddy; {no_reopen}chown -R {name}:staff {home}; ls -la {home}"
    );
    put(
        &mut files,
        "Library/LaunchDaemons/com.asoft.user-home.plist",
        Some(xml(&P::dict(vec![
            ("Label", P::s("com.asoft.user-home")),
            ("RunAtLoad", P::Bool(true)),
            ("ProgramArguments", P::Array(vec![P::s("/bin/sh"), P::s("-c"), P::Str(cmd)])),
        ]))?),
        0o644,
    );
    if let Some(kc) = &acct.kcpassword {
        put(
            &mut files,
            "Library/Preferences/com.apple.loginwindow.plist",
            Some(xml(&P::dict(vec![("autoLoginUser", P::s(name)), ("autoLoginUserUID", P::Int(501))]))?),
            0o644,
        );
        put(&mut files, "private/etc/kcpassword", Some(kc.clone()), 0o600);
    }
    put(
        &mut files,
        "Library/Preferences/com.apple.Bluetooth.plist",
        Some(plist::dumps_binary(&P::dict(vec![("BluetoothAutoSeekKeyboard", P::Int(0)), ("BluetoothAutoSeekPointingDevice", P::Int(0))]))),
        0o644,
    );
    if let Some(w) = &acct.wallpaper {
        let provider = match w.as_str() {
            "sequoia" => "com.apple.wallpaper.choice.sequoia",
            _ => return refuse("account file: wallpaper is not one this script knows", 2),
        };
        wallpaper_files(&mut files, provider, epoch);
    }
    Ok(files)
}

// ---------------------------------------------------------------------------------------------------- writing

struct Hashing<W: Write> {
    w: W,
    h: Sha256,
    at: u64,
}

impl<W: Write> Write for Hashing<W> {
    fn write(&mut self, b: &[u8]) -> std::io::Result<usize> {
        let n = self.w.write(b)?;
        self.h.update(&b[..n]);
        self.at += n as u64;
        Ok(n)
    }
    fn flush(&mut self) -> std::io::Result<()> {
        self.w.flush()
    }
}

#[derive(Debug, PartialEq)]
pub struct Made {
    pub entries: usize,
    pub kept: usize,
    pub changed: usize,
    pub added: usize,
    pub size: u64,
    pub sha256: String,
}

impl Made {
    /// The one JSON line setup_seed.py prints (Python's json.dumps).
    pub fn json(&self) -> String {
        let v = Value::Dict(vec![
            ("entries".into(), Value::from(self.entries)),
            ("kept".into(), Value::from(self.kept)),
            ("changed".into(), Value::from(self.changed)),
            ("added".into(), Value::from(self.added)),
            ("size".into(), Value::from(self.size)),
            ("sha256".into(), Value::str(&self.sha256)),
        ]);
        pyjson::dumps(&v, None, false)
    }
}

fn io(e: impl std::fmt::Display) -> Refusal {
    Refusal { why: format!("{e}"), code: 4 }
}

/// `make_seed(src, out, acct, epoch)`: @progress gets the bytes written, now and then.
pub fn make_seed(src: &Path, out: &Path, acct: &Account, epoch: i64, progress: &mut dyn FnMut(u64)) -> Result<Made, Refusal> {
    let mut f = File::open(src).map_err(io)?;
    let members = scan(&mut f).map_err(io)?;
    let by_name: HashSet<&str> = members.iter().map(|m| m.name.as_str()).collect();
    if template_names(&mut f, &members).map_err(io)?.contains(&acct.name) {
        return refuse("the name is a user or group of the template", 3);
    }
    let files = new_files(&mut f, &members, acct, epoch)?;
    let new_names: HashSet<&str> = files.iter().map(|x| x.path.as_str()).collect();
    for x in &files {
        // (rsplit('/', 1)[0]: a path with no slash is its own parent)
        let parent = x.path.rsplit_once('/').map(|p| p.0).unwrap_or(&x.path);
        if !(by_name.contains(parent) || new_names.contains(parent)) {
            return Err(Refusal { why: "a new member has no parent folder".into(), code: 4 });
        }
    }
    let changed = files.iter().filter(|x| by_name.contains(x.path.as_str())).count();
    let added = files.len() - changed;

    let mut dst = Hashing { w: std::io::BufWriter::with_capacity(8 << 20, File::create(out).map_err(io)?), h: Sha256::new(), at: 0 };
    // the members that stay as they are, header and data as stored
    let mut kept = 0usize;
    let mut buf = vec![0u8; 8 << 20];
    for (i, m) in members.iter().enumerate() {
        if new_names.contains(m.name.as_str()) {
            continue;
        }
        let end = if i + 1 < members.len() { members[i + 1].offset } else { m.data + m.size.div_ceil(512) * 512 };
        f.seek(SeekFrom::Start(m.offset)).map_err(io)?;
        let mut left = end - m.offset;
        while left > 0 {
            let n = left.min(buf.len() as u64) as usize;
            f.read_exact(&mut buf[..n]).map_err(|_| Refusal { why: "the plain seed ends inside a member".into(), code: 4 })?;
            dst.write_all(&buf[..n]).map_err(io)?;
            left -= n as u64;
        }
        kept += 1;
        if kept % 512 == 0 {
            progress(dst.at);
        }
    }
    // parents before children
    let mut order: Vec<&NewFile> = files.iter().collect();
    order.sort_by(|a, b| (a.path.matches('/').count(), &a.path).cmp(&(b.path.matches('/').count(), &b.path)));
    for x in order {
        let mut info = TarInfo::new(&x.path);
        info.mode = x.mode;
        info.uid = 0;
        info.gid = 0;
        info.mtime = epoch as i128;
        let mut head = Vec::new();
        match &x.data {
            None => {
                info.kind = pytar::DIR;
                info.write_header(&mut head);
                dst.write_all(&head).map_err(io)?;
            }
            Some(d) => {
                info.size = d.len() as i128;
                info.write_header(&mut head);
                dst.write_all(&head).map_err(io)?;
                dst.write_all(d).map_err(io)?;
                let pad = (512 - d.len() % 512) % 512;
                dst.write_all(&vec![0u8; pad]).map_err(io)?;
            }
        }
    }
    // close(): two zero blocks, then up to the next multiple of the record size
    let end = pytar::end(dst.at);
    let tail = vec![0u8; (end - dst.at) as usize];
    dst.write_all(&tail).map_err(io)?;
    dst.flush().map_err(io)?;
    let digest = crate::kernel::hex_of(&dst.h.clone().finalize());
    drop(dst);

    // read the result back: no name twice, every new member as written
    let mut check = File::open(out).map_err(io)?;
    let again = scan(&mut check).map_err(io)?;
    let mut seen = HashSet::new();
    for m in &again {
        if !seen.insert(m.name.as_str()) {
            return Err(Refusal { why: "a member is in the seed twice".into(), code: 4 });
        }
    }
    for x in &files {
        let m = again.iter().find(|m| m.name == x.path).ok_or_else(|| Refusal { why: "a new member is not in the seed".into(), code: 4 })?;
        let same = match &x.data {
            None => m.dir,
            Some(d) => !m.dir && read_member(&mut check, m).map_err(io)? == *d,
        };
        if !same {
            return Err(Refusal { why: "a new member does not read back".into(), code: 4 });
        }
    }
    let size = std::fs::metadata(out).map_err(io)?.len();
    Ok(Made { entries: again.len(), kept, changed, added, size, sha256: digest })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn account_json(extra: &str) -> String {
        format!(
            "{{\"format\": 1, \"name\": \"asoft\", \"realname\": \"asoft\", \"guid\": \"0A1B2C3D-0000-1111-2222-333344445555\", \"salt\": \"{}\", \"iterations\": 40000, \"entropy\": \"{}\", \"kcpassword\": \"{}\"{extra}}}",
            "ab".repeat(32),
            "cd".repeat(128),
            "ef".repeat(12)
        )
    }

    fn write_tmp(name: &str, text: &str) -> std::path::PathBuf {
        let p = std::env::temp_dir().join(format!("asoft-macseed-{}-{name}", std::process::id()));
        std::fs::write(&p, text).unwrap();
        p
    }

    #[test]
    fn a_good_account_is_read() {
        let p = write_tmp("a.json", &account_json(", \"wallpaper\": \"sequoia\""));
        let a = read_account(&p).unwrap();
        assert_eq!((a.name.as_str(), a.iterations, a.salt.len(), a.entropy.len()), ("asoft", 40000, 32, 128));
        assert_eq!(a.kcpassword.unwrap().len(), 12);
        assert_eq!(a.wallpaper.as_deref(), Some("sequoia"));
        std::fs::remove_file(p).ok();
    }

    #[test]
    fn refusals_have_setup_seeds_words_and_codes_and_no_values() {
        let cases = [
            (account_json("").replace("\"asoft\", \"realname\"", "\"root\", \"realname\""), 3, "the name is one macOS keeps"),
            (account_json("").replace("\"asoft\", \"realname\"", "\"_x\", \"realname\""), 3, "the name is one macOS keeps"),
            (account_json("").replace("\"asoft\", \"realname\"", "\"Asoft\", \"realname\""), 2, "the name is not a short lower-case name"),
            (account_json("").replace("40000", "999"), 2, "iterations is not a whole number from 1000 to 10000000"),
            (account_json("").replace("\"format\": 1", "\"format\": 2"), 2, "format is not 1"),
            (account_json(", \"wallpaper\": \"x\""), 2, "wallpaper is not one this script knows"),
            (account_json(", \"extra\": 1"), 2, "the keys are not the ones of format 1"),
            (account_json(", \"reopenWindows\": true"), 2, "reopenWindows is not false"),
            (account_json(", \"reopenWindows\": null"), 2, "reopenWindows is not false"),
            (account_json("").replace(&"ab".repeat(32), &"ab".repeat(31)), 2, "salt has the wrong length"),
            (account_json("").replace(&"ef".repeat(12), "zz"), 2, "kcpassword is not hex"),
            ("not json".to_string(), 2, "cannot be read as JSON"),
        ];
        for (text, code, why) in cases {
            let p = write_tmp("r.json", &text);
            let r = read_account(&p).unwrap_err();
            assert_eq!(r.code, code, "{why}");
            assert!(r.why.contains(why), "{} vs {why}", r.why);
            assert!(!r.why.contains("abab"), "a value of the file is in the reason");
            std::fs::remove_file(p).ok();
        }
    }

    #[test]
    fn a_null_kcpassword_means_no_automatic_login() {
        let p = write_tmp("n.json", &account_json("").replace(&format!("\"{}\"", "ef".repeat(12)), "null"));
        assert!(read_account(&p).unwrap().kcpassword.is_none());
        std::fs::remove_file(p).ok();
    }

    #[test]
    fn names_and_uuids() {
        assert!(short_name("asoft") && short_name("a-b_c9") && short_name(&"a".repeat(31)));
        assert!(!short_name("") && !short_name("1a") && !short_name(&"a".repeat(32)) && !short_name("A"));
        assert!(upper_uuid("0A1B2C3D-0000-1111-2222-333344445555"));
        assert!(!upper_uuid("0a1b2c3d-0000-1111-2222-333344445555"));
    }

    #[test]
    fn a_seed_made_of_a_tiny_plain_seed_reads_back() {
        // a plain seed with the folders and the two group records the job needs
        let dir = std::env::temp_dir().join(format!("asoft-macseed-seed-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let plain = dir.join("plain.seed");
        let mut tar: Vec<u8> = Vec::new();
        let mut add = |name: &str, data: Option<Vec<u8>>, mode: i128| {
            let mut i = TarInfo::new(name);
            i.mode = mode;
            i.mtime = 5;
            match &data {
                None => {
                    i.kind = pytar::DIR;
                    i.write_header(&mut tar);
                }
                Some(d) => {
                    i.size = d.len() as i128;
                    i.write_header(&mut tar);
                    tar.extend_from_slice(d);
                    tar.extend(std::iter::repeat(0).take((512 - d.len() % 512) % 512));
                }
            }
        };
        for d in ["private", "private/var", "private/var/db", "private/var/db/dslocal", "private/var/db/dslocal/nodes", "private/var/db/dslocal/nodes/Default",
            "private/var/db/dslocal/nodes/Default/groups", "private/var/db/dslocal/nodes/Default/users", "private/etc", "Library", "Library/Preferences", "Library/LaunchDaemons"] {
            add(d, None, 0o755);
        }
        let group = |n: &str| plist::dumps_binary(&P::dict(vec![("name", P::Array(vec![P::s(n)])), ("users", P::Array(vec![P::s("root")])), ("generateduid", P::s("X"))]));
        add("private/var/db/dslocal/nodes/Default/groups/admin.plist", Some(group("admin")), 0o600);
        add("private/var/db/dslocal/nodes/Default/groups/staff.plist", Some(group("staff")), 0o600);
        add("Library/Preferences/com.apple.Bluetooth.plist", Some(vec![1, 2, 3]), 0o644);
        let end = pytar::end(tar.len() as u64) as usize;
        tar.resize(end, 0);
        std::fs::write(&plain, &tar).unwrap();
        let p = write_tmp("s.json", &account_json(""));
        let acct = read_account(&p).unwrap();
        let out = dir.join("out.seed");
        let made = make_seed(&plain, &out, &acct, DEFAULT_EPOCH, &mut |_| {}).unwrap();
        // 12 folders + 3 files kept (the changed Bluetooth file is not): 14; new: user plist, AppleSetupDone, Managed Preferences (+ its plist),
        // keyboardtype, LaunchDaemon, loginwindow, kcpassword = 8 added; changed: the two groups and Bluetooth
        assert_eq!((made.kept, made.changed, made.added), (12, 3, 8), "{made:?}");
        assert_eq!(made.entries, 12 + 11);
        assert_eq!(made.size % 10240, 0);
        assert_eq!(made.sha256, crate::kernel::hex_of(&Sha256::digest(std::fs::read(&out).unwrap())));
        // the same account makes the same seed
        let again = dir.join("again.seed");
        assert_eq!(make_seed(&plain, &again, &acct, DEFAULT_EPOCH, &mut |_| {}).unwrap(), made);
        // a name the template has is refused with exit 3
        let mut taken = read_account(&p).unwrap();
        taken.name = "admin".into();
        assert_eq!(make_seed(&plain, &dir.join("x.seed"), &taken, DEFAULT_EPOCH, &mut |_| {}).unwrap_err().code, 3);
        std::fs::remove_dir_all(&dir).ok();
        std::fs::remove_file(p).ok();
    }
}
