#!/usr/bin/env bash
set -eu

ADB_BIN=${ADB_BIN:-adb}
failed=0
actions=(
  android.settings.SETTINGS
  android.settings.WIFI_SETTINGS
  android.settings.BLUETOOTH_SETTINGS
  android.settings.DISPLAY_SETTINGS
  android.settings.SOUND_SETTINGS
  android.settings.MANAGE_APPLICATIONS_SETTINGS
  android.settings.BATTERY_SAVER_SETTINGS
  android.settings.ACCESSIBILITY_SETTINGS
  android.settings.INTERNAL_STORAGE_SETTINGS
)

"$ADB_BIN" get-state >/dev/null
for action in "${actions[@]}"; do
  if ! "$ADB_BIN" shell cmd package resolve-activity --brief -a "$action" -p com.android.settings | grep -q 'com.android.settings/'; then
    printf 'SKIP %s (unavailable)\n' "$action"
    continue
  fi
  result=$("$ADB_BIN" shell am start -W -a "$action" -p com.android.settings 2>&1) || true
  if printf '%s\n' "$result" | grep -q '^Status: ok' &&
    "$ADB_BIN" shell pidof com.android.settings >/dev/null 2>&1; then
    printf 'PASS %s\n' "$action"
  else
    printf 'FAIL %s\n%s\n' "$action" "$result"
    failed=1
  fi
done
exit "$failed"
