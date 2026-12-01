#!/usr/bin/env bash
set -euo pipefail
test "$#" = 2
mode=$1
out=$2
mkdir -p "$out"
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Android SDK missing}}
{
  echo "COMMIT=${GITHUB_SHA:-local}"
  echo "RUNNER_OS=${RUNNER_OS:-unknown}"
  echo "RUNNER_ARCH=${RUNNER_ARCH:-unknown}"
  echo "RUNNER_IMAGE=${ImageOS:-unknown}"
  echo "RUNNER_IMAGE_VERSION=${ImageVersion:-unknown}"
  java -version 2>&1
  adb version
  for pkg in platform-tools platforms/android-35 build-tools/35.0.0 emulator system-images/android-35/google_apis/x86_64 system-images/android-35/google_apis_ps16k/x86_64; do
    echo "PACKAGE=$pkg"
    if [[ -f "$sdk/$pkg/source.properties" ]]; then
      grep -E '^(Pkg.Revision|AndroidVersion.ApiLevel|SystemImage.Abi|SystemImage.TagId)=' "$sdk/$pkg/source.properties" || true
    else
      echo "NOT_INSTALLED"
    fi
  done
  if [[ "$mode" == runtime ]]; then
    # Read package metadata instead of launching QEMU outside its runner environment.
    # Even emulator -version may load native audio libraries on a headless host.
    test -f "$sdk/emulator/source.properties"
    printf "EMULATOR_REVISION="
    sed -n 's/^Pkg\.Revision=//p' "$sdk/emulator/source.properties" | grep -E '^[0-9]+(\.[0-9]+)+
    for prop in ro.build.fingerprint ro.build.version.sdk ro.product.cpu.abi; do
      printf '%s=' "$prop"
      timeout 10 adb shell getprop "$prop" | tr -d '\r'
    done
    printf 'PAGE_SIZE='
    timeout 10 adb shell getconf PAGE_SIZE | tr -d '\r'
  else
    test "$mode" = build
    test -f "$sdk/platforms/android-35/source.properties"
    test -f "$sdk/build-tools/35.0.0/source.properties"
  fi
} | tee "$out/toolchain.txt"

    for prop in ro.build.fingerprint ro.build.version.sdk ro.product.cpu.abi; do
      printf '%s=' "$prop"
      timeout 10 adb shell getprop "$prop" | tr -d '\r'
    done
    printf 'PAGE_SIZE='
    timeout 10 adb shell getconf PAGE_SIZE | tr -d '\r'
  else
    test "$mode" = build
    test -f "$sdk/platforms/android-35/source.properties"
    test -f "$sdk/build-tools/35.0.0/source.properties"
  fi
} | tee "$out/toolchain.txt"
