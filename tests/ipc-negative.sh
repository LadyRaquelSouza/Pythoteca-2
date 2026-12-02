#!/usr/bin/env bash
set -euo pipefail
adb install reader/build/outputs/apk/androidTest/debug/reader-debug-androidTest.apk
adb install ipc-test/build/outputs/apk/debug/ipc-test-debug.apk
adb install ipc-test/build/outputs/apk/androidTest/debug/ipc-test-debug-androidTest.apk
run_test() {
  local output
  output=$(timeout 240 adb shell am instrument -w -r "$1")
  printf '%s\n' "$output"
  shift
  for marker in "$@"; do grep -q "$marker" <<< "$output"; done
  grep -q 'INSTRUMENTATION_CODE: -1' <<< "$output"
}
run_test br.com.pythoteca.experimental.ipctest.test/br.com.pythoteca.experimental.ipctest.ProbeTest PYTHOTECA_FOREIGN_UID_DENIED
run_test br.com.pythoteca.experimental.reader.test/br.com.pythoteca.experimental.reader.ProtocolTest CATALOG_BOUND_HTTP_ANDROID_OK CATALOG_ANDROID_CACHE_OK STUDY_READER_UI_OK STUDY_BACKUP_CONTRACT_OK PYTHOTECA_INVALID_MESSAGES_DENIED PYTHOTECA_PYTHON_EXCEPTION_RECOVERED PYTHOTECA_PYTHON_NETWORK_DENIED PYTHOTECA_WATCHDOG_OK PYTHOTECA_BUSY_OK PYTHOTECA_PROCESS_RECOVERY_OK

# Separate instrumentation invocations, with explicit force-stop between them.
reader=br.com.pythoteca.experimental.reader
runner="$reader.test/$reader.ProtocolTest"
run_progress() {
  local output
  output=$(timeout 120 adb shell am instrument -w -r -e mode "$1" "$runner")
  printf '%s\n' "$output"
  shift
  for marker in "$@"; do grep -q "$marker" <<< "$output"; done
  grep -q 'INSTRUMENTATION_CODE: -1' <<< "$output"
}
run_progress progress-seed STUDY_PROCESS_SEED_OK
adb shell am force-stop "$reader"
run_progress progress-verify STUDY_PROCESS_RECOVERY_OK STUDY_SCHEMA_COMPATIBILITY_OK

# Review checkpoints must also survive a distinct process.
run_progress review-seed REVIEW_PROCESS_SEED_OK
adb shell am force-stop "$reader"
run_progress review-verify REVIEW_PROCESS_RECOVERY_OK
