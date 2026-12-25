#!/usr/bin/env bash
# Runs the real setup on an emulator: Wireless debugging, pairing code, notification reply.
# Needs a root emulator. Run after smoke.sh.
set -uo pipefail
P=com.yahia.angleswitcher
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml; }
granted() { adb shell dumpsys package $P | grep -q "WRITE_SECURE_SETTINGS: granted=true"; }
fail() {
  echo "FAIL pairing: $1"; dump | grep -oE 'text="[^"]+"' | head -25
  adb logcat -d | grep -E "DriverSetup|E AndroidRuntime|AdbDebuggingManager|adbd" | cut -c1-260 | tail -30 | sed 's/^/LOG /'; exit 1
}
tap() {
  local b
  for _ in 1 2 3 4 5 6; do
    b=$(dump | tr '>' '\n' | grep -iF "text=\"$1" | head -1 | grep -oE 'bounds="[^"]*"' | grep -oE '[0-9]+' | tr '\n' ' ')
    [ -n "$b" ] && break; sleep 1
  done
  [ -n "$b" ] || fail "nothing to tap: $1"
  set -- $b; adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); sleep 2
}
adb logcat -c
adb shell am force-stop $P; adb shell pm revoke $P android.permission.WRITE_SECURE_SETTINGS
granted && fail "permission was not removed"
adb shell svc wifi enable; sleep 3
adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 2
tap "Start setup"; sleep 2
adb shell dumpsys wifi | grep -m1 "mWifiInfo" | cut -c1-120 | sed "s/^/LOG /"
adb shell am start -W -n com.android.settings/.SubSettings -e ":settings:show_fragment" \
  com.android.settings.development.WirelessDebuggingFragment >/dev/null; sleep 3
# Turn it on with the switch, then trust this network if Android asks.
tap "Use wireless debugging"; sleep 2
dump | grep -oE "text=\"[^\"]+\"" | head -12 | sed "s/^/LOG after switch: /"
dump | grep -q "Allow wireless debugging" && { tap "Allow\""; sleep 3; }
read -r W H < <(adb shell wm size | grep -oE "[0-9]+x[0-9]+" | tail -1 | tr x " ")
adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 4)) 400; sleep 2
tap "Pair device with pairing code"; sleep 2
CODE=$(dump | grep -oE 'text="[0-9]{6}"' | grep -oE '[0-9]{6}' | head -1)
[ -n "$CODE" ] || fail "no pairing code on screen"
echo "ok: pairing code shown"
adb shell cmd statusbar expand-notifications; sleep 2
tap "Enter code"; adb shell input text "$CODE"; sleep 1; adb shell input keyevent 66
for _ in $(seq 1 40); do granted && break; sleep 1; done
granted || fail "permission was not granted"
echo "ok: the app granted itself the permission"; sleep 2
echo "ok: Wireless debugging is now $(adb shell settings get global adb_wifi_enabled)"
adb shell cmd statusbar collapse
adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 3
dump | grep -qF "Tap an app to choose" || fail "screen did not update"
echo "PASSED pairing"
