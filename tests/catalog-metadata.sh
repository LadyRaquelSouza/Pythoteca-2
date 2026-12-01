#!/usr/bin/env bash
set -euo pipefail
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
javac --release 17 -d "$tmp" reader/src/main/java/br/com/pythoteca/experimental/reader/catalog/CatalogMetadata.java reader/src/main/java/br/com/pythoteca/experimental/reader/catalog/CatalogJson.java reader/src/main/java/br/com/pythoteca/experimental/reader/catalog/CatalogTrust.java reader/src/main/java/br/com/pythoteca/experimental/reader/catalog/CatalogCache.java reader/src/main/java/br/com/pythoteca/experimental/reader/catalog/CatalogTransport.java reader/src/main/java/br/com/pythoteca/experimental/reader/catalog/CatalogDiscovery.java reader/src/main/java/br/com/pythoteca/experimental/reader/catalog/StudyLesson.java reader/src/main/java/br/com/pythoteca/experimental/reader/catalog/ReviewBank.java tests/ReviewBankTest.java tests/CatalogStudyTest.java tests/CatalogDiscoveryTest.java tests/CatalogTransportTest.java reader/src/main/java/br/com/pythoteca/experimental/reader/catalog/CatalogTrustBundle.java tests/CatalogTrustBundleTest.java tests/CatalogCacheTest.java tests/CatalogMetadataTest.java tests/CatalogJsonTest.java tests/CatalogTrustTest.java tools/catalog/CatalogPublisher.java tests/CatalogPublisherTest.java
java -cp "$tmp" CatalogMetadataTest
java -cp "$tmp" CatalogJsonTest "$@"
java -cp "$tmp" CatalogTrustTest "$@"
java -cp "$tmp" br.com.pythoteca.experimental.reader.catalog.CatalogCacheTest
java -cp "$tmp" CatalogPublisherTest "$@"
java -cp "$tmp" br.com.pythoteca.experimental.reader.catalog.CatalogTransportTest
java -cp "$tmp" br.com.pythoteca.experimental.reader.catalog.CatalogDiscoveryTest

java -cp "$tmp" CatalogStudyTest "$@"

java -cp "$tmp" br.com.pythoteca.experimental.reader.catalog.CatalogTrustBundleTest

java -cp "$tmp" ReviewBankTest
