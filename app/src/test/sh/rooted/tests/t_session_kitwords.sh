# T-171 to T-174, T-180: the boot words of the set's kernel kit (kit_words in the session script). The app writes a "boot_words" line
# into the runtime.json root copies: a kernel.kc and a kernel.kc.gpuaddon SHA-256 and the words for that pair. The guest gets
# them only when the set's own list (image.sha256 in the stage) names exactly that pair. macOS reads its own line,
# "boot_words_mac" (a kernel.kc alone), and never iOS 27's.

KW_WORDS='asoft-jobs-cache=1 launchd_unsecure_cache=1'

# _kw_exec: the boot-args-add of the last engine start in the trace (a test may start the inner more than once)
_kw_exec() { trace_body | grep '^EXEC ' | tail -n 1 | sed -n 's/.*--set boot-args-add=\(.*\) ENV .*/\1/p'; }

# _kw_phone <kernel text> <add-on text> <words>: iOS 27's set with that kernel and add-on (fake bytes), and a runtime.json whose
# boot_words line pins the pair "kit kernel" + "kit add-on" with <words> (the app's layout: the line is the last entry)
_kw_phone() {
  inner_phone
  printf '%s\n' "$1" > "$IMG/kernel.kc"
  printf '%s\n' "$2" > "$IMG/kernel.kc.gpuaddon"
  chmod 600 "$IMG/kernel.kc" "$IMG/kernel.kc.gpuaddon"
  ph_image_sums
  _kw_k=$(printf '%s\n' 'kit kernel' | sha256sum | cut -d' ' -f1)
  _kw_a=$(printf '%s\n' 'kit add-on' | sha256sum | cut -d' ' -f1)
  _kw_json "$3"
}

_kw_json() {
  { printf '{\n  "format": 1,\n  "version": "x",\n  "session_abi": 1,\n  "image_formats": [1],\n  "xnuhost": "bin/xnuhost",\n'
    printf '  "boot_words": {"kernel": "%s", "gpu_addon": "%s", "words": "%s"}\n}\n' "$_kw_k" "$_kw_a" "$1"; } > "$STAGE/runtime/runtime.json"
  chmod 600 "$STAGE/runtime/runtime.json"
  ph_runtime_sums
}

test_T171() {
  # the pair is the set's: the words follow asoft-warm=0
  _kw_phone 'kit kernel' 'kit add-on' "$KW_WORDS"
  run_inner
  assert_rc 0
  assert_eq "asoft-warm=0 $KW_WORDS" "$(_kw_exec)"
  assert_contains "$OUT" "kernel kit boot words: the set's kernel"
  assert_contains "$OUT" "boot words: asoft-warm=0 $KW_WORDS"
  # and before the phone's zone
  printf 'Europe/Istanbul\n' > "$TD/prop/persist.sys.timezone"
  run_inner
  assert_rc 0
  assert_eq "asoft-warm=0 $KW_WORDS asoft_tz=Europe/Istanbul" "$(_kw_exec)"
}
reg T-171 inner_kit_words_for_the_pair

test_T172() {
  # a set made with an older kit (another kernel), or with another add-on, gets none
  _kw_phone 'old kernel' 'kit add-on' "$KW_WORDS"
  run_inner
  assert_rc 0
  assert_eq 'asoft-warm=0' "$(_kw_exec)"
  assert_contains "$OUT" "kernel kit boot words: none"
  _kw_phone 'kit kernel' 'older add-on' "$KW_WORDS"
  run_inner
  assert_rc 0
  assert_eq 'asoft-warm=0' "$(_kw_exec)"
  assert_contains "$OUT" "kernel kit boot words: none"
  # no add-on in the set at all
  _kw_phone 'kit kernel' 'kit add-on' "$KW_WORDS"
  rm -f "$IMG/kernel.kc.gpuaddon"
  ph_image_sums
  run_inner
  assert_rc 0
  assert_eq 'asoft-warm=0' "$(_kw_exec)"
}
reg T-172 inner_kit_words_not_for_an_old_kit_or_other_add_on

test_T173() {
  # a runtime.json without the line (a build without the words), or with words that are not name=value words, gives none
  _kw_phone 'kit kernel' 'kit add-on' "$KW_WORDS"
  printf '{\n  "format": 1,\n  "version": "x",\n  "session_abi": 1,\n  "image_formats": [1],\n  "xnuhost": "bin/xnuhost"\n}\n' > "$STAGE/runtime/runtime.json"
  ph_runtime_sums
  run_inner
  assert_rc 0
  assert_eq 'asoft-warm=0' "$(_kw_exec)"
  for _w in 'a b' 'x=1;rm' '-x=1' 'x=1 y' 'a=1 b=2 c=3 d=4 e=5' 'x=$(id)'; do
    _kw_json "$_w"
    run_inner
    assert_rc 0
    assert_eq 'asoft-warm=0' "$(_kw_exec)" "'$_w'"
  done
}
reg T-173 inner_kit_words_only_well_formed

test_T174() {
  # macOS's set never gets iOS 27's words, even when its list names the pair
  _kw_phone 'kit kernel' 'kit add-on' "$KW_WORDS"
  _g_mac
  printf 'kit kernel\n' > "$IMG/kernel.kc"
  printf 'kit add-on\n' > "$IMG/kernel.kc.gpuaddon"
  chmod 600 "$IMG/kernel.kc" "$IMG/kernel.kc.gpuaddon"
  ph_image_sums
  mv "$STAGE/image.sha256" "$STAGE/image-hostedmac.sha256"
  mv "$STAGE/image.ids" "$STAGE/image-hostedmac.ids"
  cp "$TW/ios.sha" "$STAGE/image.sha256"
  cp "$TW/ios.ids" "$STAGE/image.ids"
  chmod 600 "$STAGE/image.sha256" "$STAGE/image.ids"
  run_inner
  assert_rc 0
  assert_no_trace 'asoft-jobs-cache'
  assert_no_trace 'launchd_unsecure_cache'
  assert_not_contains "$OUT" "kernel kit boot words"
}
reg T-174 inner_kit_words_of_ios27_never_for_macos

# _km_phone <kernel text>: macOS's set with that kernel (fake bytes) and a runtime.json with both lines: iOS 27's pair and words,
# and macOS's "boot_words_mac" for "mac kit kernel"
_km_phone() {
  _kw_phone 'kit kernel' 'kit add-on' "$KW_WORDS"
  _km_k=$(printf '%s\n' 'mac kit kernel' | sha256sum | cut -d' ' -f1)
  { printf '{\n  "format": 1,\n  "version": "x",\n  "session_abi": 1,\n  "image_formats": [1],\n  "xnuhost": "bin/xnuhost",\n'
    printf '  "boot_words": {"kernel": "%s", "gpu_addon": "%s", "words": "%s"},\n' "$_kw_k" "$_kw_a" "$KW_WORDS"
    printf '  "boot_words_mac": {"kernel": "%s", "words": "asoft-vm-16k=1"}\n}\n' "$_km_k"; } > "$STAGE/runtime/runtime.json"
  chmod 600 "$STAGE/runtime/runtime.json"
  ph_runtime_sums
  [ "$1" != ios ] || return 0
  _g_mac
  printf '%s\n' "$1" > "$IMG/kernel.kc"
  chmod 600 "$IMG/kernel.kc"
  ph_image_sums
  mv "$STAGE/image.sha256" "$STAGE/image-hostedmac.sha256"
  mv "$STAGE/image.ids" "$STAGE/image-hostedmac.ids"
  cp "$TW/ios.sha" "$STAGE/image.sha256"
  cp "$TW/ios.ids" "$STAGE/image.ids"
  chmod 600 "$STAGE/image.sha256" "$STAGE/image.ids"
}

test_T180() {
  # macOS's kit kernel: its own word, no cache file, and none of iOS 27's words
  _km_phone 'mac kit kernel'
  run_inner
  assert_rc 0
  assert_contains "$(_kw_exec)" 'asoft-vm-16k=1'
  assert_contains "$OUT" "is the kit's: asoft-vm-16k=1"
  assert_no_trace 'asoft-jobs-cache'
  assert_no_trace 'asoft-cache-file'
  # switched off: the word is gone
  _km_phone 'mac kit kernel'
  run_inner bin/xnuhost full,nofastmem
  assert_rc 0
  assert_no_trace 'asoft-vm-16k'
  assert_contains "$OUT" "fast memory: the start's word has ,nofastmem"
  # a set made with an older kit: none
  _km_phone 'older mac kernel'
  run_inner
  assert_rc 0
  assert_no_trace 'asoft-vm-16k'
  assert_contains "$OUT" "kernel kit boot words: none"
  # iOS 27's set beside the same two lines: its own words, not macOS's
  _km_phone ios
  run_inner
  assert_rc 0
  assert_eq "asoft-warm=0 $KW_WORDS" "$(_kw_exec)"
}
reg T-180 inner_kit_words_macos_has_its_own_line

# T-175, T-176: the GPU pool words of iOS 27's backboardd (bb_pool in the session script): from a guest of 4096 MiB or more, as the
# engine's ram=auto sizes it from MemTotal and the floor (4960M: 4096 MiB at MemTotal 9056, 4095 -> 3840 below). Uses _mem
# (t_76_ram_floor.sh) and _g_mac (t_75_guest_set.sh).
BB_WORDS='oneios-bb-idle-max-mib=320 oneios-bb-bo-cache-mb=128'

test_T175() {
  # no /proc/meminfo: the size is not known, the defaults stay, and a line says so
  inner_phone
  run_inner
  assert_rc 0
  assert_eq 'asoft-warm=0' "$(_kw_exec)"
  assert_contains "$OUT" "gpu pool: the guest RAM is not known; the pool stays at the defaults"
  # the S25 Ultra (6144 MiB), and the line where it starts
  inner_phone
  _mem 11113
  run_inner
  assert_rc 0
  assert_eq "asoft-warm=0 $BB_WORDS" "$(_kw_exec)"
  assert_contains "$OUT" "gpu pool: the engine adds the boot arguments $BB_WORDS (guest RAM 6144 MiB)"
  assert_contains "$OUT" "boot words: asoft-warm=0 $BB_WORDS"
  inner_phone
  _mem 9056
  run_inner
  assert_rc 0
  assert_eq "asoft-warm=0 $BB_WORDS" "$(_kw_exec)"
  assert_contains "$OUT" "(guest RAM 4096 MiB)"
  # one MiB less of MemTotal gives the guest 3840 MiB: the defaults
  inner_phone
  _mem 9055
  run_inner
  assert_rc 0
  assert_eq 'asoft-warm=0' "$(_kw_exec)"
  assert_contains "$OUT" "gpu pool: the guest RAM is 3840 MiB, under 4096 MiB; the pool stays at the defaults"
  # an "8 GB" phone
  inner_phone
  _mem 7500
  run_inner
  assert_rc 0
  assert_eq 'asoft-warm=0' "$(_kw_exec)"
  # after the kernel kit's words, before the zone
  _kw_phone 'kit kernel' 'kit add-on' "$KW_WORDS"
  _mem 11113
  printf 'Europe/Istanbul\n' > "$TD/prop/persist.sys.timezone"
  run_inner
  assert_rc 0
  assert_eq "asoft-warm=0 $KW_WORDS $BB_WORDS asoft_tz=Europe/Istanbul" "$(_kw_exec)"
  # a development floor changes the guest's size, and with it the answer
  inner_phone
  _mem 8000
  run_inner
  assert_eq 'asoft-warm=0' "$(_kw_exec)"
  inner_phone
  _mem 8000
  printf '%s\n' 3584M > "$STAGE/ram-floor.dev"
  chmod 600 "$STAGE/ram-floor.dev"
  run_inner
  assert_rc 0
  assert_eq "asoft-warm=0 $BB_WORDS" "$(_kw_exec)"
  assert_contains "$OUT" "(guest RAM 4352 MiB)"
}
reg T-175 inner_gpu_pool_words_from_4096_mib

test_T176() {
  # a word the kit's words already carry is not given twice; the other one is still added
  _kw_phone 'kit kernel' 'kit add-on' "$KW_WORDS oneios-bb-idle-max-mib=512"
  _mem 11113
  run_inner
  assert_rc 0
  assert_eq "asoft-warm=0 $KW_WORDS oneios-bb-idle-max-mib=512 oneios-bb-bo-cache-mb=128" "$(_kw_exec)"
  assert_contains "$OUT" "gpu pool: the engine adds the boot arguments oneios-bb-bo-cache-mb=128 (guest RAM 6144 MiB)"
  _kw_phone 'kit kernel' 'kit add-on' "oneios-bb-idle-max-mib=512 oneios-bb-bo-cache-mb=64"
  _mem 11113
  run_inner
  assert_rc 0
  assert_eq "asoft-warm=0 oneios-bb-idle-max-mib=512 oneios-bb-bo-cache-mb=64" "$(_kw_exec)"
  assert_contains "$OUT" "gpu pool: both boot words are already given; none are added (guest RAM 6144 MiB)"
  # macOS never gets them, whatever its RAM
  inner_phone
  _g_mac
  _mem 15000
  run_inner
  assert_rc 0
  assert_no_trace 'oneios-bb'
  assert_not_contains "$OUT" "gpu pool"
}
reg T-176 inner_gpu_pool_words_given_once_never_for_macos

# T-177, T-178: iOS 27's cache file and the switch "Fast memory" (cache_file and fast_memory in the session script). The kit's
# words with asoft-vm-16k=1, a "cache_file" line in runtime.json, the table among the runtime's files and a set whose list says
# its systemos.img is the line's.

FM_WORDS='asoft-jobs-cache=1 launchd_unsecure_cache=1 asoft-vm-16k=1'
FM_SETS='--set asoft-cache-file=2 --set asoft-cache-file-table=/data/runtime/lib/cachefile-24A446.tab'

# _fm_line <systemos text>: runtime.json with the boot_words line and the cache_file line for a systemos.img of those bytes
_fm_line() {
  _fm_s=$(printf '%s\n' "$1" | sha256sum | cut -d' ' -f1)
  { printf '{\n  "format": 1,\n  "version": "x",\n  "session_abi": 1,\n  "image_formats": [1],\n  "xnuhost": "bin/xnuhost",\n'
    printf '  "boot_words": {"kernel": "%s", "gpu_addon": "%s", "words": "%s"},\n' "$_kw_k" "$_kw_a" "$FM_WORDS"
    printf '  "cache_file": {"systemos": "%s", "table": "lib/cachefile-24A446.tab"}\n}\n' "$_fm_s"; } > "$STAGE/runtime/runtime.json"
  chmod 600 "$STAGE/runtime/runtime.json"
  ph_runtime_sums
}

# _fm_phone <kernel text>: the kit's phone with a systemos.img and the table
_fm_phone() {
  _kw_phone "$1" 'kit add-on' "$FM_WORDS"
  printf 'system files\n' > "$IMG/systemos.img"
  chmod 600 "$IMG/systemos.img"
  ph_image_sums
  mkdir -p "$STAGE/runtime/lib"
  printf 'table\n' > "$STAGE/runtime/lib/cachefile-24A446.tab"
  chmod 600 "$STAGE/runtime/lib/cachefile-24A446.tab"
  _fm_line 'system files'
}

test_T177() {
  _fm_phone 'kit kernel'
  run_inner
  assert_rc 0
  assert_eq "asoft-warm=0 $FM_WORDS" "$(_kw_exec)"
  assert_contains "$(trace_body)" "$FM_SETS"
  assert_contains "$OUT" "cache file: the engine takes $FM_SETS"
  # switched off: neither the word nor the settings, the other words stay
  _fm_phone 'kit kernel'
  run_inner bin/xnuhost full,nofastmem
  assert_rc 0
  assert_eq "asoft-warm=0 $KW_WORDS" "$(_kw_exec)"
  assert_no_trace 'asoft-cache-file'
  assert_contains "$OUT" "fast memory: the start's word has ,nofastmem"
}
reg T-177 inner_cache_file_and_the_switch

test_T178() {
  # an older kernel: no kit words, so no settings
  _fm_phone 'old kernel'
  run_inner
  assert_rc 0
  assert_no_trace 'asoft-cache-file'
  assert_contains "$OUT" "cache file: not used"
  # a table made for another systemos.img: the word stays, the settings do not
  _fm_phone 'kit kernel'
  _fm_line 'other system files'
  run_inner
  assert_rc 0
  assert_eq "asoft-warm=0 $FM_WORDS" "$(_kw_exec)"
  assert_no_trace 'asoft-cache-file'
  assert_contains "$OUT" "made for another systemos.img"
  # a runtime without the line (an engine that does not know the settings)
  _fm_phone 'kit kernel'
  _kw_json "$FM_WORDS"
  run_inner
  assert_rc 0
  assert_eq "asoft-warm=0 $FM_WORDS" "$(_kw_exec)"
  assert_no_trace 'asoft-cache-file'
  assert_contains "$OUT" "this runtime has none"
}
reg T-178 inner_cache_file_not_for_another_set_or_runtime

# T-181: the two lines with kit_words alone, so that it runs where T-180 cannot (no links, no mode bits)
test_T181() {
  (
    say() { printf '%s\n' "$*"; }
    is_roots() { return 0; }
    for _f in list_parse kit_words fast_memory; do
      eval "$(sed -n "/^$_f() {/,/^}/p" "$SCRIPTS/asoft_session.sh")"
    done
    STAGE=$TW/stage181
    mkdir -p "$STAGE/runtime"
    _i=$(printf 'ios kernel\n' | sha256sum | cut -d' ' -f1)
    _a=$(printf 'add-on\n' | sha256sum | cut -d' ' -f1)
    _m=$(printf 'mac kernel\n' | sha256sum | cut -d' ' -f1)
    printf '{\n  "boot_words": {"kernel": "%s", "gpu_addon": "%s", "words": "a=1 b=2"},\n  "boot_words_mac": {"kernel": "%s", "words": "asoft-vm-16k=1"}\n}\n' "$_i" "$_a" "$_m" > "$STAGE/runtime/runtime.json"
    printf '%s  kernel.kc\n%s  kernel.kc.gpuaddon\n' "$_i" "$_a" > "$STAGE/image.sha256"
    printf '%s  kernel.kc\n' "$_m" > "$STAGE/image-hostedmac.sha256"
    SET=hosted27; ILIST=image
    kit_words > /dev/null; [ "$IN_KIT" = 'a=1 b=2' ] || exit 11
    SET=hostedmac; ILIST=image-hostedmac
    kit_words > /dev/null; [ "$IN_KIT" = 'asoft-vm-16k=1' ] || exit 12
    fast_memory full,nofastmem > /dev/null; [ -z "$IN_KIT" ] || exit 13
    # another kernel in macOS's set, a runtime without macOS's line, a set of another system
    printf '%s  kernel.kc\n' "$_i" > "$STAGE/image-hostedmac.sha256"
    kit_words > /dev/null; [ -z "$IN_KIT" ] || exit 14
    printf '%s  kernel.kc\n' "$_m" > "$STAGE/image-hostedmac.sha256"
    printf '{\n  "boot_words": {"kernel": "%s", "gpu_addon": "%s", "words": "a=1 b=2"}\n}\n' "$_m" "$_a" > "$STAGE/runtime/runtime.json"
    kit_words > /dev/null; [ -z "$IN_KIT" ] || exit 15
    SET=hosted16; kit_words > /dev/null; [ -z "$IN_KIT" ] || exit 16
    exit 0
  )
  assert_eq 0 "$?"
}
reg T-181 kit_words_function_two_lines portable

# T-179: the same decisions with the functions alone, so that they run where T-177 cannot (no links, no mode bits)
test_T179() {
  (
    say() { printf '%s\n' "$*"; }
    is_roots() { return 0; }
    for _f in list_parse list_has_name fast_memory cache_file; do
      eval "$(sed -n "/^$_f() {/,/^}/p" "$SCRIPTS/asoft_session.sh")"
    done
    STAGE=$TW/stage
    ILIST=image
    SET=hosted27
    mkdir -p "$STAGE/runtime/lib"
    printf 'table\n' > "$STAGE/runtime/lib/cachefile-24A446.tab"
    _s=$(printf 'system files\n' | sha256sum | cut -d' ' -f1)
    printf '%s  lib/cachefile-24A446.tab\n' "$_s" > "$STAGE/runtime.sha256"
    printf '%s  systemos.img\n' "$_s" > "$STAGE/image.sha256"
    printf '{\n  "cache_file": {"systemos": "%s", "table": "lib/cachefile-24A446.tab"}\n}\n' "$_s" > "$STAGE/runtime/runtime.json"
    _words='asoft-jobs-cache=1 launchd_unsecure_cache=1 asoft-vm-16k=1'
    _sets=' --set asoft-cache-file=2 --set asoft-cache-file-table=/data/runtime/lib/cachefile-24A446.tab'

    IN_KIT=$_words
    fast_memory full,hz60
    cache_file > /dev/null
    [ "$IN_KIT" = "$_words" ] || exit 11
    [ "$IN_CACHE" = "$_sets" ] || exit 12
    fast_memory full,nofastmem,hz60 > /dev/null
    cache_file > /dev/null
    [ "$IN_KIT" = 'asoft-jobs-cache=1 launchd_unsecure_cache=1' ] || exit 13
    [ -z "$IN_CACHE" ] || exit 14
    # no kit words (an older kernel), another systemos.img, another system, no table
    IN_KIT=; cache_file > /dev/null; [ -z "$IN_CACHE" ] || exit 15
    IN_KIT=$_words
    printf '%064d  systemos.img\n' 0 > "$STAGE/image.sha256"
    cache_file > /dev/null; [ -z "$IN_CACHE" ] || exit 16
    printf '%s  systemos.img\n' "$_s" > "$STAGE/image.sha256"
    SET=hostedmac; cache_file > /dev/null; [ -z "$IN_CACHE" ] || exit 17
    SET=hosted27; rm -f "$STAGE/runtime/lib/cachefile-24A446.tab"
    cache_file > /dev/null; [ -z "$IN_CACHE" ] || exit 18
    exit 0
  )
  assert_eq 0 "$?"
}
reg T-179 cache_file_functions portable
