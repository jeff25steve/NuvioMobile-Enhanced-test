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

mkdir -p "$TEMP_DIR/bin"
cat > "$TEMP_DIR/bin/curl" <<'CURL_STUB'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$*" >> "$CURL_STUB_LOG"
printf '%s' "${CURL_STUB_STATUS:-200}"
CURL_STUB
chmod +x "$TEMP_DIR/bin/curl"
export PATH="$TEMP_DIR/bin:$PATH"
export CURL_STUB_LOG="$TEMP_DIR/curl.log"

# A dedicated v4 token must be used as Bearer auth and pass the live-check contract.
TMDB_API_KEY="header.payload.signature" CURL_STUB_STATUS=200 "$CHECKER" "$TEMP_DIR/missing.properties" --verify >/dev/null
grep -Fq 'Authorization: Bearer header.payload.signature' "$CURL_STUB_LOG" || fail "v4 token was not sent as Bearer auth"

# A v3 key must be passed as the API key query parameter.
: > "$CURL_STUB_LOG"
TMDB_API_KEY="v3-demo-key" CURL_STUB_STATUS=200 "$CHECKER" "$TEMP_DIR/missing.properties" --verify >/dev/null
grep -Fq 'api_key=v3-demo-key' "$CURL_STUB_LOG" || fail "v3 key was not sent as an api_key parameter"

# Existing local.properties bundles remain a supported source.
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

# Non-success auth responses must stop the build.
if TMDB_API_KEY="v3-demo-key" CURL_STUB_STATUS=401 "$CHECKER" "$TEMP_DIR/missing.properties" --verify >/dev/null 2>&1; then
  fail "rejected TMDB credential was accepted"
fi

printf 'PASS: shared TMDB credential configuration and authentication checks\n'
