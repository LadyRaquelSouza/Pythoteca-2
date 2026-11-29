#!/usr/bin/env bash
set -euo pipefail
umask 077
[[ $# == 1 ]] || { echo "Usage: keygen.sh NEW_PRIVATE_DIRECTORY" >&2; exit 2; }
command -v git >/dev/null
command -v openssl >/dev/null
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)
parent=$(realpath -e -- "$(dirname -- "$1")")
name=$(basename -- "$1")
[[ "$name" != . && "$name" != .. && "$name" != / ]]
dest="$parent/$name"
[[ "$dest" != "$root" && "$dest" != "$root/"* ]]
if git -C "$parent" rev-parse --git-dir >/dev/null 2>&1; then
  echo "Key directory must be outside Git repositories" >&2
  exit 1
fi
[[ ! -e "$dest" && ! -L "$dest" ]]
[[ $(stat -c %u -- "$parent") == "$(id -u)" ]]
mode=$(stat -c %a -- "$parent")
(( (8#$mode & 022) == 0 ))
mkdir -m 700 -- "$dest"
complete=0
trap 'if [[ "$complete" == 0 ]]; then rm -f -- "$dest/private.pem" "$dest/public.der" "$dest/fingerprint.sha256" "$dest/check.sig" "$dest/check.bin" "$dest/check.pem"; rmdir -- "$dest" || true; fi' EXIT
# Native OpenSSL prompts, including confirmation during encryption.
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -pkeyopt rsa_keygen_pubexp:65537 -aes-256-cbc -out "$dest/private.pem"
chmod 600 -- "$dest/private.pem"
[[ $(head -n 1 -- "$dest/private.pem") == '-----BEGIN ENCRYPTED PRIVATE KEY-----' ]]
openssl pkey -in "$dest/private.pem" -pubout -outform DER -out "$dest/public.der"
openssl pkey -pubin -inform DER -in "$dest/public.der" -out "$dest/check.pem"
printf 'PYTHOTECA LOCAL KEY CHECK v1\n' > "$dest/check.bin"
openssl dgst -sha256 -sign "$dest/private.pem" -sigopt rsa_padding_mode:pkcs1 -out "$dest/check.sig" "$dest/check.bin"
[[ $(stat -c %s -- "$dest/check.sig") == 384 ]]
openssl dgst -sha256 -verify "$dest/check.pem" -signature "$dest/check.sig" "$dest/check.bin"
(cd -- "$dest" && sha256sum public.der > fingerprint.sha256)
rm -- "$dest/check.sig" "$dest/check.bin" "$dest/check.pem"
complete=1
cat -- "$dest/fingerprint.sha256"
echo CATALOG_KEY_CREATED
