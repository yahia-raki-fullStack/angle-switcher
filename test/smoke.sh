#!/usr/bin/env bash
# Opens the app on an emulator, changes a driver through the screen, and fails on any crash.
set -uo pipefail
P=com.yahia.angleswitcher
fail() { echo "FAIL: $1"; adb logcat -d | grep -E "E AndroidRuntime|DriverSetup" | tail -40; exit 1; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml; }
has() { for _ in $(seq 1 10); do dump | grep -qF "$1" && { echo "ok: $1"; return; }; sleep 1; done; dump | grep -o 'text="[^"]*"' | head -40; fail "screen does not show: $1"; }
tap() {
  local b; b=$(dump | tr '>' '\n' | grep -F "text=\"$1" | head -1 | grep -oE 'bounds="[^"]*"' | grep -oE '[0-9]+' | tr '\n' ' ')
  [ -n "$b" ] || fail "nothing to tap: $1"
  set -- $b; adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); sleep 2
}
alive() { adb logcat -d | grep -q "FATAL EXCEPTION" && fail "crash"; echo "ok: no crash after $1"; }

adb install -r "$1" || fail "install"
adb logcat -c
adb shell settings put global development_settings_enabled 1
# The slow emulator can show "not responding" messages for its own apps. Crashes are still caught in the log.
adb shell settings put global hide_error_dialogs 1
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null
# Writing the setting does not unlock the Developer options page, so unlock it the way Settings does.
adb root >/dev/null; sleep 3; adb wait-for-device
adb shell "pm enable \"com.android.settings/com.android.settings.Settings\\\$DevelopmentSettingsDashboardActivity\"" 2>&1 | sed "s/^/LOG unlock: /"
adb shell cmd package query-activities --brief -a android.settings.APPLICATION_DEVELOPMENT_SETTINGS | sed "s/^/LOG page: /"
adb shell am start -W -n $P/.MainActivity; has "Start setup"; has "Drivers on this phone"; alive "opening"

adb shell pm grant $P android.permission.POST_NOTIFICATIONS
tap "Start setup"; sleep 3
adb shell dumpsys activity services $P | grep -q "isForeground=true" || fail "setup service is not running"
adb shell dumpsys notification --noredact | grep -q "Enter the pairing code" || fail "no code notification"
top() { adb shell dumpsys activity activities | grep -m1 -E "topResumedActivity|ResumedActivity"; }
opened=no
for _ in $(seq 1 15); do top | grep -qi settings && { opened=yes; break; }; sleep 1; done
echo "in front after Start setup: $(top)"
adb logcat -d | grep -E "START u0|Displayed|DevelopmentSettings|DevSettings" | cut -c1-330 | sed "s/^/LOG /" | tail -15
if [ $opened = no ]; then
  adb shell am start -W -a android.settings.APPLICATION_DEVELOPMENT_SETTINGS | sed "s/^/LOG direct: /"
  sleep 4; echo "LOG direct, in front: $(top)"
  fail "Developer options did not open"
fi
echo "ok: setup asks for the code"; alive "starting setup"

adb shell pm grant $P android.permission.WRITE_SECURE_SETTINGS
echo "permission: $(adb shell dumpsys package $P | grep WRITE_SECURE | tail -1)"
adb shell settings put global angle_gl_driver_selection_pkgs com.example.kept
adb shell settings put global angle_gl_driver_selection_values angle
adb shell am start -W -n $P/.MainActivity; has "Tap an app to choose"
tap "Search apps"; adb shell input text com.android.settings; sleep 1; adb shell input keyevent 4; sleep 1
tap "Settings"; has "Driver for Settings"; tap "Phone maker"; sleep 1
echo "packages: $(adb shell settings get global angle_gl_driver_selection_pkgs)"
echo "values:   $(adb shell settings get global angle_gl_driver_selection_values)"
[ "$(adb shell settings get global angle_gl_driver_selection_pkgs | tr -d '\r')" = "com.example.kept,com.android.settings" ] || fail "package list"
[ "$(adb shell settings get global angle_gl_driver_selection_values | tr -d '\r')" = "angle,native" ] || fail "value list"
tap "Done"; alive "changing a driver"

tap "Download custom drivers"; has "PanVK for most Mali GPUs"
tap "PanVK for most Mali GPUs"; has "adrenotools"; alive "loading GitHub files"
echo PASSED
