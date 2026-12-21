# T-171 to T-174: the boot words of iOS 27's kernel kit (kit_words in the session script). The app writes a "boot_words" line
# into the runtime.json root copies: a kernel.kc and a kernel.kc.gpuaddon SHA-256 and the words for that pair. The guest gets
# them only when the set's own list (image.sha256 in the stage) names exactly that pair; macOS never does.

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
  # macOS's set never gets them, even when its list names the pair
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
reg T-174 inner_kit_words_never_for_macos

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
