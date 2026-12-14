#!/bin/sh
# The mobile network over a session with the guest's modem: the view at the switch (control/base/radio), the watch
# after the return and its one restart of the RIL services. T-95x.

# radio_fake <voice> <data> [airplane]: what `dumpsys telephony.registry` and the settings answer. The dump holds what a
# real one holds beside the states: cell ids, operator names, numbers. None of that may reach a log or a file.
radio_fake() {
  write_fake dumpsys <<'EOF2'
#!/bin/sh
[ -f "$ASOFT_TEST_ROOT/.asoft/registry" ] && cat "$ASOFT_TEST_ROOT/.asoft/registry"
exit 0
EOF2
  radio_dump "$1" "$2"
  mkdir -p "$TD/settings"
  printf '%s\n' "${3:-0}" > "$TD/settings/airplane_mode_on"
  printf '%s\n' '9,1' > "$TD/settings/preferred_network_mode"
  set_prop gsm.network.type LTE,Unknown
}
radio_dump() {
  cat > "$TD/registry" <<EOF2
last known state:
  Phone Id=0
    mCallState=0
    mCallIncomingNumber=+905550001122
    mServiceState={mVoiceRegState=$1(X), mDataRegState=$2(Y), mChannelNumber=1651, mOperatorAlphaLong=SECRETCELL, mOperatorNumeric=28601, isManualNetworkSelection=false(automatic), mNetworkRegistrationInfos=[NetworkRegistrationInfo{ cellIdentity=CellIdentityLte:{ mCi=123456789 mTac=4242 mAlphaLong=SECRETCELL}}]}
    mCellIdentity=CellIdentityLte:{ mCi=123456789}
  Phone Id=1
    mServiceState={mVoiceRegState=1(OUT_OF_SERVICE), mDataRegState=1(OUT_OF_SERVICE), isManualNetworkSelection=true(manual)}
  mRadioPowerState=1
local logs:
  2026-01-01T00:00:00 notifyServiceState: mServiceState={mVoiceRegState=0 SECRETCELL}
EOF2
}
radio_no_secret() {
  for _rs in "$@"; do
    case $_rs in
      *SECRETCELL*|*123456789*|*4242*|*905550001122*|*28601*|*1651*) fail "the dump leaked: $_rs" ;;
    esac
  done
}
# radio_phone <voice> <data> [airplane]: a returned-to-be session whose switch recorded that view
radio_phone() {
  ret_session
  radio_fake "$1" "$2" "${3:-0}"
  set_prop init.svc.vendor.ril-daemon running
  set_prop init.svc.vendor.ril-daemon2 running
  ret_fake getprop > "$STAGE/control/base/props"
  run_return --radio-base
  assert_rc 0
}
# radio_after: the return, then the watch it spawned (test mode only records the spawn)
radio_after() {
  ret_run app
  assert_rc 0
  assert_trace_count '^SPAWN radio .*asoft_return.sh --radio-watch ' 1
  run_return --radio-watch "$(cat "$STAGE/control/radio.watch")"
  assert_rc 0
}

test_T950() {
  radio_phone 0 0
  assert_eq 'airplane=0 pref=9,1 pref1=- type=LTE,Unknown power=ON phone0=voice:IN_SERVICE,data:IN_SERVICE,manual:false phone1=voice:OUT_OF_SERVICE,data:OUT_OF_SERVICE,manual:true
ril=vendor.ril-daemon,vendor.ril-daemon2' "$(cat "$STAGE/control/base/radio")"
  assert_contains "$OUT" 'radio: at the switch: airplane=0 '
  radio_no_secret "$OUT" "$(cat "$STAGE/control/base/radio" "$STAGE/return.log")"
}
reg T-950 radio_view_whitelisted

test_T951() {
  radio_phone 0 0
  radio_after
  assert_contains "$OUT" 'radio: after the return (+0 s): airplane=0 '
  assert_contains "$OUT" 'radio: verdict: a phone is in service (+150 s); nothing was restarted'
  assert_no_trace 'PROP ctl.restart .*ril'
  radio_no_secret "$(cat "$STAGE/return.log")"
}
reg T-951 radio_no_repair_in_service

test_T952() {
  radio_phone 1 0
  radio_dump 1 1
  radio_after
  assert_trace_count '^PROP ctl.restart vendor.ril-daemon$' 1
  assert_trace_count '^PROP ctl.restart vendor.ril-daemon2$' 1
  assert_trace_count '^PROP ctl.restart .*ril' 2
  assert_contains "$OUT" 'radio: no phone is in service (+60 s) although one was at the switch'
  assert_contains "$OUT" 'radio: restart asked for: vendor.ril-daemon vendor.ril-daemon2'
  assert_contains "$OUT" 'radio: verdict: no phone is in service (+150 s); the RIL services were restarted once'
  assert_no_trace 'sys.powerctl'
}
reg T-952 radio_repair_once

test_T953() {
  radio_phone 0 0
  radio_dump 1 1
  printf '%s\n' 1 > "$TD/settings/airplane_mode_on"
  radio_after
  assert_contains "$OUT" 'nothing is restarted: airplane mode is not off now'
  assert_no_trace 'PROP ctl.restart .*ril'
}
reg T-953 radio_no_repair_airplane

test_T954() {
  radio_phone 1 1
  radio_after
  assert_contains "$OUT" 'nothing is restarted: no phone was in service at the switch'
  assert_no_trace 'PROP ctl.restart .*ril'
}
reg T-954 radio_no_repair_never_in_service

test_T955() {
  ret_session
  radio_fake 0 0
  ret_run app
  assert_rc 0
  assert_no_trace '^SPAWN radio'
  assert_not_contains "$(cat "$STAGE/return.log")" 'radio:'
}
reg T-955 radio_nothing_without_cell

test_T956() {
  radio_phone 0 0
  radio_dump 1 1
  ret_run app
  assert_rc 0
  # a new start removes control/state while the watch runs
  hook_nap_after 20 'rm -f "$ASOFT_TEST_ROOT/data/adb/asoft-ios/control/state"'
  run_return --radio-watch "$(cat "$STAGE/control/radio.watch")"
  assert_rc 0
  assert_contains "$OUT" 'radio: after the return'
  assert_no_trace 'PROP ctl.restart .*ril'
  assert_not_contains "$OUT" 'verdict'
}
reg T-956 radio_ends_with_new_session

test_T959() {
  ret_session
  radio_fake 0 0
  run_return --radio-base
  radio_dump 1 1
  radio_after
  assert_contains "$OUT" 'nothing is restarted: no RIL service ran at the switch'
  assert_no_trace 'PROP ctl.restart .*ril'
}
reg T-959 radio_no_repair_without_ril_services

# the switch: the view is taken only with the start word ",cell", and a phone without a registry does not stop it
test_T957() {
  sess_phone
  radio_fake 0 0
  sess_quick_stop
  run_sess bin/xnuhost 1 full,hz60,cell 600
  assert_rc 0
  assert_contains "$OUT" 'radio: at the switch: airplane=0 '
  assert_file "$STAGE/control/base/radio"
  radio_no_secret "$OUT" "$(cat "$STAGE/control/base/radio" "$STAGE/return.log")"
}
reg T-957 radio_switch_with_cell

test_T958() {
  sess_phone
  radio_fake 0 0
  sess_quick_stop
  run_sess
  assert_rc 0
  assert_nofile "$STAGE/control/base/radio"
  assert_not_contains "$OUT" 'radio:'
}
reg T-958 radio_switch_without_cell
