#!/usr/bin/env bash
set -euo pipefail
test "$#" = 1
page=$(adb shell getconf PAGE_SIZE | tr -d '\r')
echo "PAGE_SIZE=$page"
test "$page" = "$1"
case "$page" in
  4096) bash tests/ipc-smoke.sh; bash tests/ipc-negative.sh ;;
  16384) bash tests/page16k.sh ;;
  *) exit 2 ;;
esac
