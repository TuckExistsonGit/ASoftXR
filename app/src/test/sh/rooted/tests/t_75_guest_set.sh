# T-B8 to T-B10: R-14.13, the system a session takes: bin/guest.set names the app's folder (hosted27, iOS 27's, when there is
# none; hostedmac for macOS) and with it the image set, the Data store and the stem of the image lists in the stage.

# _g_fresh: a new good phone (the test's folder emptied first)
_g_fresh() {
  rm -rf "${T:?}"/* "${T:?}"/.[!.]*
  new_phone
  good_phone
}

# _g_put <text>: put guest.set with the text on standard input
_g_put() {
  printf '%s' "$1" > "$TW/gs"
  RUN_IN=$TW/gs
  run_root put guest.set "$(size_of "$TW/gs")" "$(sha_of "$TW/gs")"
  RUN_IN=/dev/null
}

# _g_mac: macOS's set and store beside iOS 27's (a copy of the fake set), its image lists in the stage as
# image-hostedmac.*, iOS 27's lists left as they are; IMG and DATA name macOS's from here on
_g_mac() {
  cp "$STAGE/image.sha256" "$TW/ios.sha"
  cp "$STAGE/image.ids" "$TW/ios.ids"
  IMG=$APP/files/hostedmac/image
  DATA=$APP/files/hostedmac/run/data
  mkdir -p "$IMG" "$DATA"
  chmod 700 "$APP/files/hostedmac" "$APP/files/hostedmac/run" "$IMG" "$DATA"
  printf '%s\n' '{"format":"asoft1","version":"27.2.1","build":"26B131","device":"VirtualMac2,1"}' > "$IMG/manifest.json"
  printf 'a small fake macOS disk image\n' > "$IMG/os.img"
  chmod 600 "$IMG/manifest.json" "$IMG/os.img"
  ph_image_sums
  mv "$STAGE/image.sha256" "$STAGE/image-hostedmac.sha256"
  mv "$STAGE/image.ids" "$STAGE/image-hostedmac.ids"
  cp "$TW/ios.sha" "$STAGE/image.sha256"
  cp "$TW/ios.ids" "$STAGE/image.ids"
  chmod 600 "$STAGE/image.sha256" "$STAGE/image.ids"
  printf 'hostedmac\n' > "$STAGE/bin/guest.set"
  chmod 600 "$STAGE/bin/guest.set"
}

test_TB8() {
  good_phone
  run_root status
  assert_out_line "@@RESULT script guest.set none"
  assert_out_line "@@RESULT set hosted27"
  _g_put "hostedmac${EOL}"
  assert_rc 0
  check_answer
  assert_closing '@@OK put'
  assert_eq hostedmac "$(cat "$STAGE/bin/guest.set")"
  assert_mode "$STAGE/bin/guest.set" 600
  run_root status
  assert_out_line "@@RESULT script guest.set $(sha_of "$STAGE/bin/guest.set")"
  assert_out_line "@@RESULT set hostedmac"
  # macOS's folder has no set yet: the status says so, iOS 27's lists do not count for it
  assert_out_line "@@RESULT image none"
  assert_out_line "@@RESULT image-lists none"
  _keep=$(sha_of "$STAGE/bin/guest.set")
  for _c in "other${EOL}" hostedmac "hostedmac${EOL}x${EOL}" "hosted27${EOL}${EOL}" "${EOL}" "hostedmac ${EOL}"; do
    _g_put "$_c"
    assert_rc 2 "content: $_c"
    check_answer
    assert_eq "$_keep" "$(sha_of "$STAGE/bin/guest.set")" "the old file stays"
    assert_nofile "$STAGE/bin/guest.set.new"
  done
  _g_put "$(printf '%017d' 0)"
  assert_rc 3
  assert_match '^@@REFUSED usage: ' "$OUT"
  # back to iOS 27
  _g_put "hosted27${EOL}"
  assert_rc 0
  run_root status
  assert_out_line "@@RESULT set hosted27"
  assert_out_line "@@RESULT image present"
  assert_out_line "@@RESULT image-lists present"
}
reg T-B8 put_guest_set

test_TB9() {
  good_phone
  # a store a session left with root's owner: no other system before it is given back
  mkdir -p "$STAGE/control"
  printf '%s %s %s\n' "$(/usr/bin/id -u)" "$(/usr/bin/id -g)" "u:object_r:app_data_file:s0:c35,c258,c512,c768" > "$STAGE/control/store.owner"
  _g_put "hostedmac${EOL}"
  assert_rc 2
  check_answer
  assert_contains "$OUT" "still root"
  assert_nofile "$STAGE/bin/guest.set"
  # the same system is no change
  _g_put "hosted27${EOL}"
  assert_rc 0
  : > "$STAGE/control/store.given"
  _g_put "hostedmac${EOL}"
  assert_rc 0
  # a guest.set that is a link or not one of the words: no app folder at all (as a bad app.path)
  rm -f "$STAGE/bin/guest.set"
  ln -s "$STAGE/bin/app.path" "$STAGE/bin/guest.set"
  run_root status
  assert_out_line "@@RESULT set none"
  assert_out_line "@@RESULT image none"
  rm -f "$STAGE/bin/guest.set"
  printf 'hostedios\n' > "$STAGE/bin/guest.set"
  chmod 600 "$STAGE/bin/guest.set"
  run_root status
  assert_out_line "@@RESULT set none"
  run_root image-list
  assert_rc 2
}
reg T-B9 guest_set_store_and_bad_files

test_TB10() {
  good_phone
  _g_mac
  # image-list lists macOS's set into its own lists; iOS 27's stay as they are
  rm -f "$STAGE/image-hostedmac.sha256" "$STAGE/image-hostedmac.ids"
  _ios=$(sha_of "$STAGE/image.sha256")
  run_root image-list
  assert_rc 0
  check_answer
  assert_out_line "@@RESULT image-list 2 $(($(size_of "$IMG/manifest.json") + $(size_of "$IMG/os.img")))"
  assert_file "$STAGE/image-hostedmac.sha256"
  assert_file "$STAGE/image-hostedmac.ids"
  assert_mode "$STAGE/image-hostedmac.sha256" 600
  assert_eq "$_ios" "$(sha_of "$STAGE/image.sha256")" "iOS 27's list stays"
  run_root status
  assert_out_line "@@RESULT set hostedmac"
  assert_out_line "@@RESULT image present"
  assert_out_line "@@RESULT image-lists present"
  # the preflight checks macOS's set against its lists
  run_session --preflight bin/xnuhost 1 full
  assert_rc 0
  printf 'changed\n' >> "$IMG/os.img"
  run_session --preflight bin/xnuhost 1 full
  assert_rc 2
  # the session binds macOS's set and store
  inner_phone
  _g_mac
  run_inner
  assert_rc 0
  assert_trace_order '^MOUNT --bind /data/adb/asoft-ios/runtime /data/adb/asoft-ios/view/runtime$' \
    '^MOUNT --bind /data/data/com.asoft.ios.dev/files/hostedmac/image /data/adb/asoft-ios/view/image$' \
    '^MOUNT --bind /data/data/com.asoft.ios.dev/files/hostedmac/run/data /data/adb/asoft-ios/view/data$' '^EXEC '
  assert_no_trace 'files/hosted27'
}
reg T-B10 guest_set_mac_places

test_TB11() {
  good_phone
  _g_mac
  # a mount of macOS's folder that a session left is a session that never returned (R-14.10 with R-14.13)
  ph_mountinfo "300 100 0:60 / /data/data/com.asoft.ios.dev/files/hostedmac/image rw - tmpfs tmpfs rw"
  run_session --preflight bin/xnuhost 1 full
  assert_rc 2
  assert_contains "$OUT" "session is open or never returned"
  # and one of iOS 27's folder too, whichever system is chosen now
  _g_fresh
  _g_mac
  ph_mountinfo "300 100 0:60 /data/com.asoft.ios.dev/files/hosted27/run/data /somewhere rw - ext4 /dev/x rw"
  run_session --preflight bin/xnuhost 1 full
  assert_rc 2
  assert_contains "$OUT" "session is open or never returned"
}
reg T-B11 guest_set_mount_searches
