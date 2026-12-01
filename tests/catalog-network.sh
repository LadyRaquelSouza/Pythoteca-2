#!/usr/bin/env bash
set -euo pipefail
mkdir -p network-evidence
diagnostics() {
  timeout 20 adb logcat -b crash -d > network-evidence/crash.log 2>&1 || true
  timeout 20 adb logcat -b system -b main -d -t 1500 > network-evidence/system-main.log 2>&1 || true
  timeout 20 adb shell dumpsys activity exit-info br.com.pythoteca.experimental.reader > network-evidence/exit-info.txt 2>&1 || true
  timeout 10 adb shell cat /proc/meminfo > network-evidence/memory-after.txt 2>&1 || true
  tail -n 80 network-evidence/crash.log || true
  cat network-evidence/exit-info.txt || true
}
trap 'rc=$?; if [ "$rc" -ne 0 ]; then diagnostics; fi' EXIT
# Boot completion alone does not establish a responsive package manager.
timeout 60 adb wait-for-device
ready=false
for attempt in $(seq 1 15); do
  if [[ "$(timeout 5 adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]] &&
     timeout 5 adb shell pm path android >/dev/null 2>&1; then
    ready=true
    break
  fi
  sleep 2
done
test "$ready" = true
sleep 10
adb shell cat /proc/meminfo > network-evidence/memory-before.txt
page=$(adb shell getconf PAGE_SIZE | tr -d '\r')
printf 'PAGE_SIZE=%s\n' "$page" | tee network-evidence/page-size.txt
if [[ $# == 1 ]]; then
  [[ "$1" == 4096 || "$1" == 16384 ]]
  test "$page" = "$1"
elif [[ $# != 0 ]]; then
  exit 2
fi
adb install -r reader/build/outputs/apk/debug/reader-debug.apk
adb install -r reader/build/outputs/apk/androidTest/debug/reader-debug-androidTest.apk
timeout 120 adb shell am instrument -w -r -e mode catalog-network br.com.pythoteca.experimental.reader.test/br.com.pythoteca.experimental.reader.ProtocolTest 2>&1 | tee network-evidence/instrumentation.txt
grep -q 'CATALOG_LIVE_HTTPS_OK' network-evidence/instrumentation.txt
grep -q 'INSTRUMENTATION_CODE: -1' network-evidence/instrumentation.txt
# Separate the two instrumentations; preserve both independent result gates.
adb shell am force-stop br.com.pythoteca.experimental.reader
timeout 120 adb shell am instrument -w -r -e mode catalog-tls br.com.pythoteca.experimental.reader.test/br.com.pythoteca.experimental.reader.ProtocolTest 2>&1 | tee network-evidence/tls-instrumentation.txt
grep -q 'CATALOG_TLS_NEGATIVE_OK' network-evidence/tls-instrumentation.txt
grep -q 'INSTRUMENTATION_CODE: -1' network-evidence/tls-instrumentation.txt
