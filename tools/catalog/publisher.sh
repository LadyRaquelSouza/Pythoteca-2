#!/usr/bin/env bash
set -euo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
src="$root/reader/src/main/java/br/com/pythoteca/experimental/reader/catalog"
javac --release 17 -d "$tmp" "$src/CatalogMetadata.java" "$src/CatalogJson.java" "$src/CatalogTrust.java" "$root/tools/catalog/CatalogPublisher.java"
java -cp "$tmp" CatalogPublisher "$@"
