#!/bin/bash
# The setup's own tool for the app (no helper VM): tools/setup-native, built with OneiOS's prelink and image crates (MIT) for arm64
# Android, into app/src/oneios/jniLibs/arm64-v8a/libasoftsetup.so (git-ignored, like libioslog.so: every build carries it).
#   bash tools/build-setup-native.sh          (in WSL; the Rust toolchain with the aarch64-linux-android target and an Android NDK)
#   bash tools/build-setup-native.sh host     the same for this PC, target/release/asoft-setup in WORK (for the proofs)
#   bash tools/build-setup-native.sh test     cargo test of our crate and of the crates it uses, on the PC (no Android)
# ONEIOS: the OneiOS checkout (default /mnt/d/asoft-android/oneios-src), read only: a copy of tools/oneios-tool is what is built;
# NDK: the NDK folder (default /root/android-build/ndk, r29); WORK: where the copy is built (default /root/wt/native-setup-build,
# kept, so that a second build is fast); API: the Android API level of the linker (24).
# Nothing is downloaded when the cargo caches hold the crates (Cargo.lock pins them).
# The whole script is one `flock /root/asoft-build.lock bash tools/build-setup-native.sh [test]` on the shared WSL (it takes the lock itself
# below when it is not held already: the first line of work).
# Reproducible: the copy is made from the checkout's files, the one patch is the sed below, the build is `cargo build --release
# --locked`-style (offline, the lock file of the checkout) with strip; the same sources give the same bytes (RUSTFLAGS is empty,
# the remap flags below take the paths out). The result's SHA-256 is what app/src/main/assets/hosted/setup-tool.json records.
set -eu
HERE=$(cd "$(dirname "$0")/.." && pwd)
ONEIOS=${ONEIOS:-/mnt/d/asoft-android/oneios-src}
NDK=${NDK:-/root/android-build/ndk}
WORK=${WORK:-/root/wt/native-setup-build}
API=${API:-24}
export PATH="$HOME/.cargo/bin:$PATH"
TOOL=$ONEIOS/tools/oneios-tool
[ -f "$TOOL/Cargo.toml" ] || { echo "build-setup-native: no oneios-tool in $ONEIOS" >&2; exit 1; }
if [ -z "${ASOFT_BUILD_LOCKED:-}" ]; then
    ASOFT_BUILD_LOCKED=1 exec flock /root/asoft-build.lock bash "$0" "$@"
fi
mkdir -p "$WORK"
# a copy of the workspace (the checkout stays as it is), our crate added as a member
rsync -a --delete --exclude target --exclude tests "$TOOL/" "$WORK/"
rm -rf "$WORK/crates/asoft-setup"
mkdir -p "$WORK/crates/asoft-setup"
cp -r "$HERE/tools/setup-native/Cargo.toml" "$HERE/tools/setup-native/src" "$WORK/crates/asoft-setup/"
cd "$WORK"
# our changes to OneiOS's own crates (tools/setup-native/patches, applied in order to the copy; a patch that does not apply stops the build)
for p in "$HERE"/tools/setup-native/patches/*.patch; do
    patch -p1 --no-backup-if-mismatch < "$p"
done
if [ "${1:-}" = test ]; then
    exec cargo test --release --offline -p asoft-setup
fi
if [ "${1:-}" = check ]; then
    cargo check --offline -p asoft-setup --message-format short 2>&1 | grep -aE "error|warning: unused" | head -60 || true
    exit 0
fi
if [ "${1:-}" = host ]; then
    # the same crate for this PC (x86_64 Linux): what the proofs that need a 14 GB image run, where no Android device or emulator has the room
    cargo build --release --offline -p asoft-setup
    ls -l target/release/asoft-setup
    exit 0
fi
BIN=$(echo "$NDK"/toolchains/llvm/prebuilt/*/bin)
[ -x "$BIN/aarch64-linux-android$API-clang" ] || { echo "build-setup-native: no aarch64-linux-android$API-clang in $BIN" >&2; exit 1; }
# the libc crate has no copy_file_range for Android (the seed writer uses it): the system call instead
sed -i 's/libc::copy_file_range(/libc::syscall(libc::SYS_copy_file_range as libc::c_long, /' crates/oneios-image/src/seed.rs
export CC_aarch64_linux_android=$BIN/aarch64-linux-android$API-clang
export AR_aarch64_linux_android=$BIN/llvm-ar
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=$BIN/aarch64-linux-android$API-clang
export CARGO_PROFILE_RELEASE_STRIP=true
export RUSTFLAGS="--remap-path-prefix=$WORK=/src --remap-path-prefix=$HOME=/home"
cargo build --release --offline --target aarch64-linux-android -p asoft-setup
OUT=$HERE/app/src/oneios/jniLibs/arm64-v8a
mkdir -p "$OUT"
cp target/aarch64-linux-android/release/asoft-setup "$OUT/libasoftsetup.so"
ls -l "$OUT/libasoftsetup.so"
sha256sum "$OUT/libasoftsetup.so"
echo "built from OneiOS $(git -C "$ONEIOS" rev-parse --short HEAD 2>/dev/null || echo '?') (its working tree may hold other changes)"
pin=$HERE/app/src/main/assets/hosted/setup-tool.json
if [ -f "$pin" ]; then
    want=$(python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["sha256"])' "$pin")
    got=$(sha256sum "$OUT/libasoftsetup.so" | cut -d' ' -f1)
    if [ "$got" != "$want" ]; then
        echo "build-setup-native: libasoftsetup.so is $got, setup-tool.json records $want" >&2
        exit 1
    fi
    echo "build-setup-native: the hash setup-tool.json records"
fi
