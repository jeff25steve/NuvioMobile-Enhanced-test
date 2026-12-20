#!/usr/bin/env bash
set -euo pipefail

properties_file="${1:-local.properties}"

if [[ -n "${TMDB_API_KEY:-}" ]]; then
  if [[ "${GITHUB_ACTIONS:-}" == "true" ]]; then
    printf '::add-mask::%s\n' "$TMDB_API_KEY"
  fi
  printf 'TMDB application credential detected from TMDB_API_KEY environment secret.\n'
  exit 0
fi

if [[ -f "$properties_file" ]] && awk '
  /^[[:space:]]*#/ { next }
  /^[[:space:]]*TMDB_API_KEY[[:space:]]*=/ {
    separator = index($0, "=")
    value = substr($0, separator + 1)
    gsub(/^[[:space:]]+|[[:space:]\r]+$/, "", value)
    if (length(value) > 0) found = 1
  }
  END { exit(found ? 0 : 1) }
' "$properties_file"; then
  if [[ "${GITHUB_ACTIONS:-}" == "true" ]]; then
    awk '
      /^[[:space:]]*#/ { next }
      /^[[:space:]]*TMDB_API_KEY[[:space:]]*=/ {
        separator = index($0, "=")
        value = substr($0, separator + 1)
        gsub(/^[[:space:]]+|[[:space:]\r]+$/, "", value)
        if (length(value) > 0) printf "::add-mask::%s\n", value
      }
    ' "$properties_file"
  fi
  printf 'TMDB application credential detected in runtime properties.\n'
  exit 0
fi

cat >&2 <<'MESSAGE'
Missing the shared TMDB application credential.
Set the GitHub Actions secret TMDB_API_KEY, or include a non-empty
TMDB_API_KEY property in NUVIO_LOCAL_PROPERTIES_BASE64. This is the
Nuvio app credential; users must not be required to provide personal keys.
MESSAGE
exit 1
