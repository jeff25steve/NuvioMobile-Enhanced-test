#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
CHECKER="$ROOT_DIR/scripts/require-tmdb-app-credential.sh"
TEMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TEMP_DIR"' EXIT

fail() {
  printf 'FAIL: %s\n' "$1" >&2
  exit 1
}

[[ -x "$CHECKER" ]] || fail "credential checker is missing or not executable"

# A dedicated Actions secret should satisfy the runtime credential requirement.
TMDB_API_KEY="shared-v4-token" "$CHECKER" "$TEMP_DIR/missing.properties" >/dev/null

# The existing encoded local.properties bundle remains a supported source.
printf 'OTHER_KEY=unused\nTMDB_API_KEY=local-v3-key\n' > "$TEMP_DIR/local.properties"
TMDB_API_KEY= "$CHECKER" "$TEMP_DIR/local.properties" >/dev/null

# Empty or commented-out properties must not make a build look configured.
printf '# TMDB_API_KEY=commented-out\nTMDB_API_KEY=   \n' > "$TEMP_DIR/blank.properties"
if TMDB_API_KEY= "$CHECKER" "$TEMP_DIR/blank.properties" >/dev/null 2>&1; then
  fail "blank TMDB_API_KEY was accepted"
fi

if TMDB_API_KEY= "$CHECKER" "$TEMP_DIR/missing.properties" >/dev/null 2>&1; then
  fail "missing TMDB_API_KEY was accepted"
fi

printf 'PASS: shared TMDB credential configuration checks\n'
