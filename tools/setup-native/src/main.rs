//! asoft-setup: what the app's setup runs on the phone instead of a helper VM. One binary, built from OneiOS's own crates (MIT):
//!
//!   asoft-setup prelink ...   OneiOS's `oneios-tool prelink` (roots, hosted, match, align, emit, audit, ...), unchanged
//!   asoft-setup image ...     OneiOS's `oneios-tool image` (im4p, hashes, tree-copy, seed-pack, apfs-ls, ...), unchanged
//!   asoft-setup seed-mac ...  the macOS seed job (seedmac.rs: the OS volume read from its records, setup_seed.py in Rust)
//!   asoft-setup kernel ...    the kernel job (setup/phone/jobs/hosted27-kernel.sh and its three siblings), in Rust: kernel.kc,
//!                             its chunk hash list, the audit's counts and sums.txt; see kernel.rs
//!
//! The first two are the same code as the `oneios-tool` the kernel kit carries, reached through the same clap layout, so a step
//! gives the same bytes and the same exit status. `kernel` runs them as child processes of this binary (as the script did), so
//! a step's memory goes back to the phone when it ends and a stopped job leaves no child behind (kernel::spawn).

mod apfscopy;
mod kernel;
mod macseed;
mod plist;
mod seedmac;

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
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let status = match Top::try_parse_from(&args) {
        Ok(top) => match top.tool {
            Tool::Prelink { command } => oneios_prelink::main(command),
            Tool::Image { command } => oneios_image::main(command),
            Tool::Kernel(a) => kernel::main(a),
            Tool::SeedMac(a) => seedmac::main_mac(a),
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
