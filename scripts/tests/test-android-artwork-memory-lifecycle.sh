#!/bin/sh
set -eu

ROOT_DIR="${1:-$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)}"
SOURCE="$ROOT_DIR/composeApp/src/androidMain/kotlin/com/nuvio/app/NuvioApplication.kt"

[ -s "$SOURCE" ] || {
  echo "FAIL: Android application image-loader source is missing." >&2
  exit 1
}

grep -Fq 'import coil3.memoryCacheMaxSizePercentWhileInBackground' "$SOURCE" || {
  echo "FAIL: Android image-loader background cache policy import is missing." >&2
  exit 1
}

grep -Fq '.memoryCacheMaxSizePercentWhileInBackground(0.0)' "$SOURCE" || {
  echo "FAIL: Coil must release strong image-cache references while the app UI is backgrounded." >&2
  exit 1
}

grep -Fq '.memoryCachePolicy(CachePolicy.ENABLED)' "$SOURCE" &&
  grep -Fq '.diskCachePolicy(CachePolicy.ENABLED)' "$SOURCE" || {
  echo "FAIL: foreground and disk image caching must remain enabled." >&2
  exit 1
}

[ "$(grep -Fc '.memoryCacheMaxSizePercentWhileInBackground(0.0)' "$SOURCE")" -eq 1 ] || {
  echo "FAIL: the background cache budget must have one explicit Android ImageLoader owner." >&2
  exit 1
}

printf 'PASS: Android artwork memory cache is released while UI is backgrounded; foreground and disk caches remain enabled.\n'
