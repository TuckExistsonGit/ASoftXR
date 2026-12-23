//! asoft-setup: what the app's setup runs on the phone instead of a helper VM. One binary, built from OneiOS's own crates (MIT):
//!
//!   asoft-setup prelink ...   OneiOS's `oneios-tool prelink` (roots, hosted, match, align, emit, audit, ...), unchanged
//!   asoft-setup image ...     OneiOS's `oneios-tool image` (im4p, hashes, tree-copy, seed-pack, apfs-ls, ...), unchanged
//!   asoft-setup seed-mac ...  the macOS seed job (seedmac.rs: the OS volume read from its records, setup_seed.py in Rust)
//!   asoft-setup kernel ...    the kernel job (setup/phone/jobs/hosted27-kernel.sh and its three siblings), in Rust: kernel.kc,
//!                             its chunk hash list, the audit's counts and sums.txt; see kernel.rs
//!
//!   asoft-setup ios7-root ... iOS 7's root volume (raw HFS+) out of Apple's encrypted DMG (ios7_dmg.rs)
//!   asoft-setup ios7-image ...the iOS 7 image set from that volume, the APFS volume written here (ios7.rs, ios7_apfs.rs)
//!   asoft-setup ios7-update ..a finished iOS 7 set again with another kit, from its own os.img (ios7.rs, ios7_undo.rs)
//!
//! The first two are the same code as the `oneios-tool` the kernel kit carries, reached through the same clap layout, so a step
//! gives the same bytes and the same exit status. `kernel` runs them as child processes of this binary (as the script did), so
//! a step's memory goes back to the phone when it ends and a stopped job leaves no child behind (kernel::spawn).

mod apfscopy;
mod ios7;
mod ios7_apfs;
mod ios7_dmg;
mod ios7_hfs;
mod ios7_sign;
#[cfg(test)]
mod ios7_test;
mod ios7_undo;
mod kernel;
mod macseed;
mod plist;
mod hk_guests;
mod rt_cfg;
mod rt_hook;
mod rt_texts;
mod rt_tree;
mod rt_tweaks;
mod seedhook;
mod seedmac;
mod seedrooms;

use clap::{Parser, Subcommand};

#[derive(Parser)]
#[command(name = "asoft-setup", about = "the app's setup jobs (tools/setup-native)", args_override_self = true)]
struct Top {
    #[command(subcommand)]
    tool: Tool,
}

#[derive(Subcommand)]
enum Tool {
    /// The kernel collection's steps (OneiOS kernel/prelink/build.sh)
    Prelink {
        #[command(subcommand)]
        command: oneios_prelink::Command,
    },
    /// The image tool
    Image {
        #[command(subcommand)]
        command: oneios_image::Command,
    },
    /// The kernel job: kernel.kc and what goes with it, from Apple's kernelcache and the kernel kit
    Kernel(kernel::Args),
    /// The macOS seed job: data.seed for an account, from the OS volume of os.img
    SeedMac(seedmac::Args),
    /// The seed job of a system whose seed a Python hook changes (iOS 27, iOS 16, watchOS)
    SeedHook(seedhook::Args),
    /// image-hook over folders (the tests': an OS volume as a folder), the ported hook of rt_hook.rs
    HookDir(HookDirArgs),
    /// image-hook-ios16 / image-hook-watchos over folders (the tests'), and make-identity
    GuestDir(GuestDirArgs),
    /// The HFS+ root volume out of iOS 7's encrypted root file system DMG
    Ios7Root(ios7_dmg::Args),
    /// The iOS 7 image set (os.img, os.img.hashes, trust cache, data.seed, manifest.json) from the HFS+ root volume
    Ios7Image(ios7::Args),
    /// A finished iOS 7 set with another kit: its new files in a folder of their own
    Ios7Update(ios7::UpdateArgs),
}

#[derive(clap::Args, Debug)]
struct HookDirArgs {
    #[arg(long)]
    root: std::path::PathBuf,
    #[arg(long)]
    data: std::path::PathBuf,
    #[arg(long)]
    overlay: std::path::PathBuf,
    #[arg(long)]
    owners: std::path::PathBuf,
    #[arg(long)]
    info: std::path::PathBuf,
    #[arg(long, default_value = "")]
    build: String,
    #[arg(long)]
    helpers: Option<std::path::PathBuf>,
    #[arg(long)]
    metal_plugin: Option<std::path::PathBuf>,
    #[arg(long)]
    scale: Option<i64>,
    #[arg(long, default_value = "", allow_hyphen_values = true)]
    roottweak_args: String,
    #[arg(long)]
    config: std::path::PathBuf,
}

#[derive(clap::Args, Debug)]
struct GuestDirArgs {
    /// ios16, watchos, visionos, identity or identity-vision
    #[arg(long)]
    kind: String,
    #[arg(long)]
    root: Option<std::path::PathBuf>,
    #[arg(long)]
    sysroot: Option<std::path::PathBuf>,
    #[arg(long)]
    data: Option<std::path::PathBuf>,
    #[arg(long)]
    overlay: Option<std::path::PathBuf>,
    #[arg(long)]
    owners: Option<std::path::PathBuf>,
    #[arg(long)]
    info: Option<std::path::PathBuf>,
    #[arg(long)]
    build: Option<String>,
    #[arg(long)]
    scale: Option<String>,
    #[arg(long)]
    autolock: Option<String>,
    /// identity: the device tree in, the identity.adt out
    #[arg(long)]
    src: Option<std::path::PathBuf>,
    #[arg(long)]
    out: Option<std::path::PathBuf>,
}

fn guest_dir(a: GuestDirArgs) -> i32 {
    let run = || -> Result<(), String> {
        if a.kind == "identity" || a.kind == "identity-vision" {
            let make = if a.kind == "identity" { hk_guests::make_identity } else { hk_guests::make_identity_vision };
            let line = make(a.src.as_ref().ok_or("--src")?, a.out.as_ref().ok_or("--out")?)?;
            println!("{line}");
            return Ok(());
        }
        let root = rt_tree::DirRoot(rt_tree::Tree::new(a.root.as_ref().ok_or("--root")?, "root", true)?);
        let sys = match &a.sysroot {
            Some(p) => Some(rt_tree::DirRoot(rt_tree::Tree::new(p, "sys", true)?)),
            None => None,
        };
        let g = hk_guests::GuestArgs {
            data: a.data.clone().ok_or("--data")?,
            overlay: a.overlay.clone().ok_or("--overlay")?,
            owners: a.owners.clone(),
            info: a.info.clone(),
            build: a.build.clone(),
            scale: a.scale.clone(),
            autolock: a.autolock.clone(),
            plain_keybag: false,
        };
        match a.kind.as_str() {
            "ios16" => hk_guests::ios16(&root, sys.as_ref().map(|r| r as &dyn rt_tree::OsRoot), &g),
            "watchos" => hk_guests::watchos(&root, &g),
            "visionos" => hk_guests::visionos(&root, &g),
            other => Err(format!("kind {other}")),
        }
    };
    match run() {
        Ok(()) => 0,
        Err(e) => {
            eprintln!("{e}");
            1
        }
    }
}

fn hook_dir(a: HookDirArgs) -> i32 {
    let tree = match rt_tree::Tree::new(&a.root, "root", true) {
        Ok(t) => t,
        Err(e) => {
            eprintln!("{e}");
            return 1;
        }
    };
    let root = rt_tree::DirRoot(tree);
    let h = rt_hook::HookArgs {
        data: a.data,
        overlay: a.overlay,
        owners: a.owners,
        info: a.info,
        build: a.build,
        helpers: a.helpers,
        metal_plugin: a.metal_plugin,
        camera_plugin: None,
        scale: a.scale,
        roottweak_args: a.roottweak_args,
        config: a.config,
    };
    match rt_hook::run(&root, &h) {
        Ok(report) => {
            print!("{report}");
            0
        }
        Err(e) => {
            eprintln!("{e}");
            1
        }
    }
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let status = match Top::try_parse_from(&args) {
        Ok(top) => match top.tool {
            Tool::Prelink { command } => oneios_prelink::main(command),
            Tool::Image { command } => oneios_image::main(command),
            Tool::Kernel(a) => kernel::main(a),
            Tool::SeedMac(a) => seedmac::main_mac(a),
            Tool::SeedHook(a) => seedhook::main(a),
            Tool::HookDir(a) => hook_dir(a),
            Tool::GuestDir(a) => guest_dir(a),
            Tool::Ios7Root(a) => ios7_dmg::main(a),
            Tool::Ios7Image(a) => ios7::main(a),
            Tool::Ios7Update(a) => ios7::main_update(a),
        },
        Err(e) if !e.use_stderr() => {
            let _ = e.print();
            0
        }
        Err(e) => match args.get(1).map(String::as_str) {
            Some("image") => {
                eprintln!("{}", oneios_image::usage());
                1
            }
            Some("prelink") => {
                let _ = e.print();
                oneios_prelink::refused(&e)
            }
            _ => {
                let _ = e.print();
                2
            }
        },
    };
    std::process::exit(status);
}
