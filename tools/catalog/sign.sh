#!/usr/bin/env bash
set -euo pipefail
umask 077
if [[ $# != 4 ]]; then
  echo "Usage: sign.sh STAGING PRIVATE_PEM TRUSTED_PUBLIC_DER GENERATION" >&2
  exit 2
fi
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)
stage=$(realpath -e -- "$1")
key=$(realpath -e -- "$2")
pub=$(realpath -e -- "$3")
generation=$4
[[ -d "$stage" && -f "$key" && -f "$pub" ]]
[[ ! -L "$2" && ! -L "$3" ]]
[[ "$key" != "$stage" && "$key" != "$stage/"* && "$key" != "$root/"* ]]
# Refuse unencrypted PEM, broad permissions, and keys in a Git working tree.
[[ $(stat -c %u -- "$key") == "$(id -u)" ]]
mode=$(stat -c %a -- "$key")
(( (8#$mode & 077) == 0 ))
[[ $(head -n 1 -- "$key") == '-----BEGIN ENCRYPTED PRIVATE KEY-----' ]]
if git -C "$(dirname -- "$key")" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "Private key must be outside Git working trees" >&2
  exit 1
fi
[[ ! -e "$stage/manifest.sig" && ! -L "$stage/manifest.sig" ]]
bash "$root/tools/catalog/publisher.sh" check "$stage" "$generation"
# Same filesystem as staging, but outside its publication tree.
tmp=$(mktemp -d -- "$(dirname -- "$stage")/.pythoteca-sign.XXXXXXXX")
trap 'rm -rf -- "$tmp"' EXIT
# OpenSSL prompts for the password; no passphrase arguments or env vars.
openssl dgst -sha256 -sign "$key" -sigopt rsa_padding_mode:pkcs1 -out "$tmp/manifest.sig" "$stage/manifest.bin"
bash "$root/tools/catalog/publisher.sh" verify-detached "$stage" "$pub" "$generation" "$tmp/manifest.sig"
# Hard link installs a complete verified signature, refusing overwrite.
ln -T -- "$tmp/manifest.sig" "$stage/manifest.sig"
echo CATALOG_SIGN_OK
