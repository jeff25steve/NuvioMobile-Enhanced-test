#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
COMMON="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/streams/StreamLinkCacheStorage.kt"
REPOSITORY="$ROOT_DIR/composeApp/src/commonMain/kotlin/com/nuvio/app/features/streams/StreamLinkCacheRepository.kt"
ANDROID="$ROOT_DIR/composeApp/src/androidMain/kotlin/com/nuvio/app/features/streams/StreamLinkCacheStorage.android.kt"
IOS="$ROOT_DIR/composeApp/src/iosMain/kotlin/com/nuvio/app/features/streams/StreamLinkCacheStorage.ios.kt"

fail() { echo "FAIL: $*" >&2; exit 1; }
require() { grep -Fq "$2" "$1" || fail "$1 is missing '$2'."; }

require "$COMMON" 'fun loadEntryForProfile(hashedKey: String, profileId: Int): String?'
require "$COMMON" 'fun saveEntryForProfile(hashedKey: String, payload: String, profileId: Int)'
require "$COMMON" 'ProfileScopedKey.of(hashedKey, profileId)'
require "$ANDROID" 'actual fun loadEntryForProfile(hashedKey: String, profileId: Int)'
require "$ANDROID" 'actual fun saveEntryForProfile(hashedKey: String, payload: String, profileId: Int)'
require "$ANDROID" 'streamLinkCacheStorageKey(hashedKey, profileId)'
require "$IOS" 'actual fun loadEntryForProfile(hashedKey: String, profileId: Int)'
require "$IOS" 'actual fun saveEntryForProfile(hashedKey: String, payload: String, profileId: Int)'
require "$IOS" 'streamLinkCacheStorageKey(hashedKey, profileId)'
require "$REPOSITORY" 'StreamLinkCacheStorage.loadEntryForProfile(storageKey, profileId)'
require "$REPOSITORY" 'StreamLinkCacheStorage.saveEntryForProfile(storageKey, payload, profileId)'

echo "PASS: explicit profile identity reaches both platform storage adapters without re-scoping through the active profile."
