# T-184: R-7.8a, the guest's own halt. A session whose engine ended (control/watch.why "engine") after macOS's Shut Down or
# Restart came back because the guest asked, not because the engine failed: the return reads the end of session/xnuhost.log.

# _gh_log <name>: session/xnuhost.log of the case (the lines are the ones of phone run cmb14, 2026-12-14)
_gh_log() {
  _l=$STAGE/session/xnuhost.log
  rm -f "$_l"
  _gh_pre() { printf '%s\n' '[1.000] guest     launchd quiesce complete' '[1.001] guest     syncing disks... Killing all processes'; }
  _gh_reboot() { # <flags>: the line launchd prints, twice (log and unified log)
    printf '%s\n' "[2.000] guest     [System Event] [1] [INFO] [Subsystem: launchd] [Event: system] Will be calling reboot(2) with flags: 0x$1" \
      "[2.000] guest     com.apple.xpc.launchd|2026-12-14 05:19:34.813264 (system) <Notice>: Will be calling reboot(2) with flags: 0x$1"
  }
  _gh_halt() { printf '%s\n' '[2.556] guest     IOServicePH::systemHalt took 0 ms'; }
  _gh_panic() { printf '%s\n' '[2.720] guest     panic(cpu 6 caller 0xfffffff00a379af0): vnode_rele_ext: vp 0x27ef73d670 usecount -ve : -1.' \
    '[2.743] xnuhost I stopping: the guest halted on cpu6 (reason 2, code 0)'; }
  case $1 in
    shutdown) { _gh_pre; _gh_reboot 8; _gh_halt; } > "$_l" ;;
    shutdown-panic) { _gh_pre; _gh_reboot 8; _gh_halt; _gh_panic; } > "$_l" ;;
    restart) { _gh_pre; _gh_reboot 0; _gh_halt; } > "$_l" ;;
    restart-panic) { _gh_pre; _gh_reboot 0; _gh_halt; _gh_panic; } > "$_l" ;;
    flags-a) { _gh_reboot a; _gh_halt; } > "$_l" ;;
    flags-100) { _gh_reboot 100; _gh_halt; } > "$_l" ;;
    reboot-only) { _gh_pre; _gh_reboot 8; } > "$_l" ;;
    halt-only) { _gh_pre; _gh_halt; } > "$_l" ;;
    halt-before-reboot) { _gh_halt; _gh_reboot 8; } > "$_l" ;;
    old-pair-then-reboot) { _gh_reboot 0; _gh_halt; _gh_reboot 8; } > "$_l" ;;
    panic-only) { _gh_pre; _gh_panic; } > "$_l" ;;
    far) { _gh_reboot 8; _gh_halt; awk 'BEGIN { for (i = 0; i < 1500; i++) printf "[3.000] guest     a line of ordinary engine output that is long enough to fill the tail %d\n", i }'; } > "$_l" ;;
    binary) { _gh_pre; printf '\001\002 Will be calling reboot(2) with flags: 0x8\200\n'; _gh_halt; } > "$_l" ;;
    empty) : > "$_l" ;;
  esac
}

# _gh_case <watch.why> <log case|none|link> <expected cause line pattern>
_gh_case() {
  ret_reset
  ret_session
  printf '%s\n' "$1" > "$STAGE/control/watch.why"
  case $2 in
    none) rm -f "$STAGE/session/xnuhost.log" ;;
    link) printf '%s\n' 'x' > "$TW/otherlog"; _gh_log shutdown; mv "$STAGE/session/xnuhost.log" "$TW/otherlog"; ln -s "$TW/otherlog" "$STAGE/session/xnuhost.log" ;;
    *) _gh_log "$2" ;;
  esac
  ret_run watcher
  assert_inplace
  assert_match "^$3\$" "$(ret_cause)" "return.cause for watch.why '$1', log '$2'"
}

test_T184() {
  _gh_case engine shutdown 'guest [0-9]+ booted shutdown'
  _gh_case engine shutdown-panic 'guest [0-9]+ booted shutdown'
  _gh_case engine restart 'guest [0-9]+ booted restart'
  _gh_case engine restart-panic 'guest [0-9]+ booted restart'
  _gh_case engine flags-a 'guest [0-9]+ booted shutdown'
  _gh_case engine flags-100 'guest [0-9]+ booted restart'
  _gh_case engine binary 'guest [0-9]+ booted shutdown'
  # everything else stays as it was
  _gh_case engine reboot-only 'engine [0-9]+ booted'
  _gh_case engine halt-only 'engine [0-9]+ booted'
  _gh_case engine halt-before-reboot 'engine [0-9]+ booted'
  _gh_case engine old-pair-then-reboot 'engine [0-9]+ booted'
  _gh_case engine panic-only 'engine [0-9]+ booted'
  _gh_case engine empty 'engine [0-9]+ booted'
  _gh_case engine none 'engine [0-9]+ booted'
  _gh_case engine link 'engine [0-9]+ booted'
  _gh_case engine far 'engine [0-9]+ booted'
  # another reason is not turned into the guest's halt by the log
  _gh_case nostart shutdown 'nostart [0-9]+ booted'
  _gh_case request shutdown 'asked [0-9]+ booted'
}
reg T-184 return_cause_guest_halt

# T-185: R-7.8a, the engine killed for memory: the kernel log names the engine's pid (control/xnuhost.pid)
_oom_dmesg() { # <body of the fake dmesg: lines printed>
  write_fake dmesg <<EOS
#!/bin/sh
cat <<'EOD'
$1
EOD
EOS
}

# _oom_case <watch.why> <dmesg lines|-> <pid file text|none> <log case|none> <cause pattern>
_oom_case() {
  ret_reset
  ret_session
  printf '%s\n' "$1" > "$STAGE/control/watch.why"
  case $3 in
    none) rm -f "$STAGE/control/xnuhost.pid" ;;
    *) printf '%s\n' "$3" > "$STAGE/control/xnuhost.pid" ;;
  esac
  case $4 in none) rm -f "$STAGE/session/xnuhost.log" ;; *) _gh_log "$4" ;; esac
  if [ "$2" = - ]; then rm -f "$T/bin/dmesg"; else _oom_dmesg "$2"; fi
  ret_run watcher
  assert_inplace
  assert_match "^$5\$" "$(ret_cause)" "return.cause for watch.why '$1', dmesg '$2', pid '$3'"
}

test_T185() {
  _k='[294267.781331] Out of memory: Killed process 20009 (xnuhost) total-vm:127627952kB, anon-rss:240kB, file-rss:0kB, shmem-rss:6502280kB, UID:0 pgtables:14600kB oom_score_adj:500'
  _o='[1.000] some other kernel line
[2.000] Killed process 31 (other) total-vm:1kB
'
  _oom_case engine "$_o$_k" 20009 none 'engine [0-9]+ booted oom'
  _oom_case engine "$_o[3.1] Killed process 20009 (xnuhost) x" 20009 none 'engine [0-9]+ booted oom'
  _oom_case engine "[3.1] Out of memory: Killed process 20009" 20009 none 'engine [0-9]+ booted oom'
  # not this engine
  _oom_case engine "[3.1] Out of memory: Killed process 2000 (xnuhost) x" 20009 none 'engine [0-9]+ booted'
  _oom_case engine "[3.1] Out of memory: Killed process 200099 (xnuhost) x" 20009 none 'engine [0-9]+ booted'
  _oom_case engine "[3.1] Out of memory: Killed process 31 (xnuhost) x" 20009 none 'engine [0-9]+ booted'
  _oom_case engine "[3.1] nothing happened" 20009 none 'engine [0-9]+ booted'
  _oom_case engine "$_k" none none 'engine [0-9]+ booted'
  _oom_case engine "$_k" abc none 'engine [0-9]+ booted'
  _oom_case engine - 20009 none 'engine [0-9]+ booted'
  # a dmesg that fails
  ret_reset; ret_session
  printf '%s\n' engine > "$STAGE/control/watch.why"
  write_fake dmesg <<'EOS'
#!/bin/sh
echo "dmesg: denied" >&2
exit 1
EOS
  ret_run watcher
  assert_inplace
  assert_match '^engine [0-9]+ booted$' "$(ret_cause)"
  # the guest's own halt wins; another reason does not read dmesg
  _oom_case engine "$_k" 20009 shutdown 'guest [0-9]+ booted shutdown'
  _oom_case nostart "$_k" 20009 none 'nostart [0-9]+ booted'
}
reg T-185 return_cause_engine_oom
