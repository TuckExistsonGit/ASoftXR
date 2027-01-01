#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Build depac-visionos.map ephemerally from visionOS 27.2 (24N120) firmware.
# No Apple firmware bytes are committed or kept after this script exits.
#
# Usage:
#   tools/build-visionos-depac-map.sh --pacscan /path/to/pacscan --out depac-visionos.map \
#     [--config setup/hosted-vision.json] [--work /tmp/visionos-depac]
#
# Requires:
#   - pacscan built from alpersamur3/asoft-hosted (0.2.3/engine or 0.2.4/engine), plain mode (NO --x1)
#   - Linux: ipsw (blacktop/ipsw) for AEA decryption + apfs-fuse for mounting os.img
#   - macOS: built-in aea + hdiutil (alternative local path; see script caveats below)
set -euo pipefail

PACSCAN=""
OUT=""
CONFIG="setup/hosted-vision.json"
WORK="${RUNNER_TEMP:-/tmp}/visionos-depac"
GPU_ADDON_PATH=""

while [ $# -gt 0 ]; do
  case "$1" in
    --pacscan) PACSCAN="$2"; shift 2 ;;
    --out) OUT="$2"; shift 2 ;;
    --config) CONFIG="$2"; shift 2 ;;
    --work) WORK="$2"; shift 2 ;;
    --gpu-addon) GPU_ADDON_PATH="$2"; shift 2 ;;
    *) echo "ERROR: unknown argument: $1" >&2; exit 2 ;;
  esac
done

if [ -z "$PACSCAN" ] || [ -z "$OUT" ]; then
  echo "Usage: $0 --pacscan PATH --out PATH [--config setup/hosted-vision.json] [--work DIR] [--gpu-addon PATH]" >&2
  exit 2
fi
if [ ! -x "$PACSCAN" ]; then
  echo "ERROR: pacscan binary not executable: $PACSCAN" >&2
  exit 1
fi
if [ ! -f "$CONFIG" ]; then
  echo "ERROR: config not found: $CONFIG" >&2
  exit 1
fi

mkdir -p "$WORK/dl" "$WORK/mnt" "$WORK/maps"
MNT="$WORK/mnt"
OS_IMG=""
CLEANED=0

cleanup() {
  if [ "$CLEANED" -eq 1 ]; then return; fi
  CLEANED=1
  set +e
  if mountpoint -q "$MNT" 2>/dev/null; then
    fusermount3 -u "$MNT" 2>/dev/null || fusermount -u "$MNT" 2>/dev/null || umount "$MNT" 2>/dev/null || true
  fi
  if [ "$(uname -s)" = "Darwin" ]; then
    hdiutil detach "$MNT" -force >/dev/null 2>&1 || true
  fi
  echo "Cleaning up ephemeral firmware directory: $WORK"
  rm -rf "$WORK"
}
trap cleanup EXIT INT TERM

# Read exact public URLs and expected hashes from setup/hosted-vision.json.
read_cfg() {
  python3 - "$CONFIG" "$1" <<'PY'
import json, sys
cfg = json.load(open(sys.argv[1], "r", encoding="utf-8"))
expr = sys.argv[2]
if expr == "ipsw_url":
    print(cfg["source"]["url"])
elif expr == "ipsw_sha256":
    print(cfg["source"]["sha256"])
elif expr == "os_member":
    for m in cfg["source"]["members"]:
        if m.get("role") == "os":
            print(m["name"])
            break
elif expr == "os_sha256":
    for f in cfg["files"]:
        if f.get("role") == "os":
            print(f["sha256"])
            break
elif expr == "addon_url":
    print(cfg.get("gpuAddon", {}).get("package", {}).get("url", ""))
elif expr == "addon_sha256":
    print(cfg.get("gpuAddon", {}).get("package", {}).get("sha256", ""))
elif expr == "addon_file_sha256":
    print(cfg.get("gpuAddon", {}).get("sha256", ""))
PY
}

IPSW_URL="$(read_cfg ipsw_url)"
OS_MEMBER="$(read_cfg os_member)"
OS_SHA256="$(read_cfg os_sha256)"
ADDON_URL="$(read_cfg addon_url)"
ADDON_PKG_SHA256="$(read_cfg addon_sha256)"
ADDON_FILE_SHA256="$(read_cfg addon_file_sha256)"

echo "Target IPSW: $IPSW_URL"
echo "OS member:   $OS_MEMBER"

# 1. Extract OS member (method 0 stored uncompressed in the IPSW) and decrypt AEA.
if [ "$(uname -s)" = "Darwin" ]; then
  echo "Downloading OS member on macOS via full IPSW..."
  curl -fSL -o "$WORK/dl/visionos.ipsw" "$IPSW_URL"
  unzip -j -o "$WORK/dl/visionos.ipsw" "$OS_MEMBER" -d "$WORK/dl"
  rm -f "$WORK/dl/visionos.ipsw"
  AEA_FILE="$WORK/dl/$(basename "$OS_MEMBER")"
  OS_IMG="$WORK/dl/os.img"
  echo "Decrypting AEA via macOS aea..."
  aea decrypt -i "$AEA_FILE" -o "$OS_IMG"
  rm -f "$AEA_FILE"
else
  if ! command -v ipsw >/dev/null 2>&1; then
    echo "ERROR: 'ipsw' CLI (blacktop/ipsw) is required on Linux to extract/decrypt $OS_MEMBER." >&2
    exit 1
  fi
  if ! command -v apfs-fuse >/dev/null 2>&1; then
    echo "ERROR: 'apfs-fuse' is required on Linux to mount decrypted os.img." >&2
    exit 1
  fi

  echo "Downloading $OS_MEMBER from Apple CDN (remote zip range via ipsw or full IPSW fallback)..."
  if ipsw download ipsw --remote --pattern "^$(printf '%s' "$OS_MEMBER" | sed 's/[.]/\\./g')$" \
      --output "$WORK/dl" "$IPSW_URL" 2>/dev/null; then
    AEA_FILE="$(find "$WORK/dl" -name "$(basename "$OS_MEMBER")" -type f | head -n1 || true)"
  else
    AEA_FILE=""
  fi
  if [ -z "${AEA_FILE:-}" ] || [ ! -f "$AEA_FILE" ]; then
    echo "Remote member fetch unavailable; falling back to full IPSW download..."
    curl -fSL -o "$WORK/dl/visionos.ipsw" "$IPSW_URL"
    unzip -j -o "$WORK/dl/visionos.ipsw" "$OS_MEMBER" -d "$WORK/dl"
    rm -f "$WORK/dl/visionos.ipsw"
    AEA_FILE="$WORK/dl/$(basename "$OS_MEMBER")"
  fi

  echo "Decrypting AEA archive ($AEA_FILE)..."
  # NOTE: Public Apple IPSWs use an AEA key retrievable by blacktop/ipsw (`ipsw fw aea`).
  # If Apple requires a separate key/fcs-key not embedded or publicly resolvable, this step will fail cleanly.
  ipsw fw aea "$AEA_FILE" --output "$WORK/dl"
  rm -f "$AEA_FILE"
  OS_IMG="$(find "$WORK/dl" -name "*.dmg" -o -name "*.img" | head -n1 || true)"
  if [ -z "$OS_IMG" ] || [ ! -f "$OS_IMG" ]; then
    echo "ERROR: decrypted OS disk image not found in $WORK/dl" >&2
    exit 1
  fi
fi

# Verify decrypted image hash when present (warn rather than hard-fail if raw container differs).
GOT_OS_SHA="$(sha256sum "$OS_IMG" 2>/dev/null | awk '{print $1}' || shasum -a 256 "$OS_IMG" | awk '{print $1}')"
if [ -n "$OS_SHA256" ] && [ "$GOT_OS_SHA" != "$OS_SHA256" ]; then
  echo "WARNING: os.img sha256 ($GOT_OS_SHA) != setup/hosted-vision.json ($OS_SHA256)" >&2
  echo "         (Expected if ipsw outputs a UDIF/DMG wrapper instead of raw APFS.)" >&2
fi

# 2. Mount APFS rootfs read-only.
if [ "$(uname -s)" = "Darwin" ]; then
  hdiutil attach -readonly -nobrowse -mountpoint "$MNT" "$OS_IMG"
  ROOTFS="$MNT"
else
  apfs-fuse -o allow_other "$OS_IMG" "$MNT" 2>/dev/null || apfs-fuse "$OS_IMG" "$MNT"
  if [ -d "$MNT/root" ]; then
    ROOTFS="$MNT/root"
  else
    ROOTFS="$MNT"
  fi
fi

# 3. Scan dyld_shared_cache_arm64e (plain mode: NO --x1, matching 0.2.3/engine depac=on).
MAPS=()
DSC_MAIN="$(find "$ROOTFS" -name "dyld_shared_cache_arm64e" -type f 2>/dev/null | head -n1 || true)"
if [ -n "$DSC_MAIN" ] && [ -f "$DSC_MAIN" ]; then
  echo "Scanning dyld shared cache: $DSC_MAIN"
  "$PACSCAN" --codemap "$WORK/maps/cache.map" "$DSC_MAIN"
  MAPS+=("$WORK/maps/cache.map")
else
  echo "WARNING: dyld_shared_cache_arm64e not found under $ROOTFS" >&2
fi

# 4. Scan root filesystem Mach-O tree.
echo "Scanning root filesystem tree: $ROOTFS"
"$PACSCAN" --codemap "$WORK/maps/rootfs.map" "$ROOTFS"
MAPS+=("$WORK/maps/rootfs.map")

# 5. Optionally scan kernel.kc.gpuaddon (provided via --gpu-addon or fetched from hosted-vision.json URL).
if [ -n "$GPU_ADDON_PATH" ] && [ -f "$GPU_ADDON_PATH" ]; then
  echo "Scanning provided GPU add-on: $GPU_ADDON_PATH"
  if "$PACSCAN" --codemap "$WORK/maps/addon.map" "$GPU_ADDON_PATH"; then
    MAPS+=("$WORK/maps/addon.map")
  else
    echo "WARNING: pacscan could not read the GPU add-on (kernel collection, not a plain Mach-O); continuing with OS + dyld cache map only." >&2
  fi
elif [ -n "$ADDON_URL" ]; then
  echo "Attempting opportunistic download of GPU add-on: $ADDON_URL"
  if curl -fSL -o "$WORK/dl/gpuaddon.tar.gz" "$ADDON_URL" 2>/dev/null; then
    GOT_PKG_SHA="$(sha256sum "$WORK/dl/gpuaddon.tar.gz" 2>/dev/null | awk '{print $1}' || shasum -a 256 "$WORK/dl/gpuaddon.tar.gz" | awk '{print $1}')"
    if [ -z "$ADDON_PKG_SHA256" ] || [ "$GOT_PKG_SHA" = "$ADDON_PKG_SHA256" ]; then
      mkdir -p "$WORK/dl/addon"
      tar -xzf "$WORK/dl/gpuaddon.tar.gz" -C "$WORK/dl/addon"
      ADDON_BIN="$WORK/dl/addon/kernel.kc.gpuaddon"
      if [ -f "$ADDON_BIN" ]; then
        GOT_BIN_SHA="$(sha256sum "$ADDON_BIN" 2>/dev/null | awk '{print $1}' || shasum -a 256 "$ADDON_BIN" | awk '{print $1}')"
        if [ -z "$ADDON_FILE_SHA256" ] || [ "$GOT_BIN_SHA" = "$ADDON_FILE_SHA256" ]; then
          echo "Scanning GPU add-on: $ADDON_BIN"
          if "$PACSCAN" --codemap "$WORK/maps/addon.map" "$ADDON_BIN"; then
            MAPS+=("$WORK/maps/addon.map")
          else
            echo "WARNING: pacscan could not read the GPU add-on (kernel collection, not a plain Mach-O); continuing with OS + dyld cache map only." >&2
          fi
        else
          echo "WARNING: kernel.kc.gpuaddon SHA mismatch (got $GOT_BIN_SHA, want $ADDON_FILE_SHA256); skipping." >&2
        fi
      fi
    else
      echo "WARNING: GPU add-on tarball SHA mismatch (got $GOT_PKG_SHA, want $ADDON_PKG_SHA256); skipping." >&2
    fi
  else
    echo "WARNING: $ADDON_URL not reachable (may be 404/unpublished yet); continuing with OS + dyld cache map only." >&2
  fi
fi

# 6. Merge all partial maps into the final depac-visionos.map.
mkdir -p "$(dirname "$OUT")"
echo "Merging ${#MAPS[@]} map(s) into $OUT ..."
"$PACSCAN" --merge "$OUT" "${MAPS[@]}"
ls -lh "$OUT"
echo "Done. All ephemeral Apple firmware files will be deleted on exit."
