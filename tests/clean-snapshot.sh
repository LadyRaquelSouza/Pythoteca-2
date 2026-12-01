#!/usr/bin/env bash
set -euo pipefail
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?}}
test "$(sed -n 's/^Pkg\.Revision=//p' "$sdk/emulator/source.properties")" = 37.3.10
test "$(sed -n 's/^Pkg\.Revision=//p' "$sdk/platform-tools/source.properties")" = 37.0.3
test "$(sed -n 's/^Pkg\.Revision=//p' "$sdk/system-images/android-35/google_apis/x86_64/source.properties")" = 9
test "$(timeout 15 adb shell getconf PAGE_SIZE | tr -d '\r')" = 4096
test "$(timeout 15 adb shell getprop sys.boot_completed | tr -d '\r')" = 1
test "$(timeout 15 adb shell getprop ro.build.fingerprint | tr -d '\r')" = 'google/sdk_gphone64_x86_64/emu64xa:15/AE3A.240806.043/12960925:userdebug/dev-keys'
packages=$(timeout 20 adb shell pm list packages | tr -d '\r')
test -n "$packages"
if grep -Fq 'br.com.pythoteca' <<< "$packages"; then
  echo "Unexpected Pythoteca package in clean snapshot" >&2
  exit 1
fi
echo CLEAN_SNAPSHOT_ENVIRONMENT_OK
