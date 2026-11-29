#!/usr/bin/env bash
set -euo pipefail
adb install -r reader/build/outputs/apk/debug/reader-debug.apk
adb install -r reader/build/outputs/apk/androidTest/debug/reader-debug-androidTest.apk
output=$(timeout 120 adb shell am instrument -w -r -e mode catalog-network br.com.pythoteca.experimental.reader.test/br.com.pythoteca.experimental.reader.ProtocolTest)
printf '%s\n' "$output"
grep -q 'CATALOG_LIVE_HTTPS_OK' <<< "$output"
grep -q 'INSTRUMENTATION_CODE: -1' <<< "$output"
