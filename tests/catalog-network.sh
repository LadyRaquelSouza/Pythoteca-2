#!/usr/bin/env bash
set -euo pipefail
mkdir -p network-evidence
trap 'rc=$?; if [ "$rc" -ne 0 ]; then adb logcat -b crash -d > network-evidence/crash.log 2>&1 || true; adb shell dumpsys activity exit-info br.com.pythoteca.experimental.reader > network-evidence/exit-info.txt 2>&1 || true; fi' EXIT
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
timeout 120 adb shell am instrument -w -r -e mode catalog-tls br.com.pythoteca.experimental.reader.test/br.com.pythoteca.experimental.reader.ProtocolTest 2>&1 | tee network-evidence/tls-instrumentation.txt
grep -q 'CATALOG_TLS_NEGATIVE_OK' network-evidence/tls-instrumentation.txt
grep -q 'INSTRUMENTATION_CODE: -1' network-evidence/tls-instrumentation.txt
