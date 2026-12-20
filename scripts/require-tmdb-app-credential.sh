#!/usr/bin/env bash
set -euo pipefail

properties_file="local.properties"
verify_auth=false
for argument in "$@"; do
  case "$argument" in
    --verify) verify_auth=true ;;
    *)
      if [[ "$properties_file" != "local.properties" ]]; then
        printf 'Unexpected argument: %s\n' "$argument" >&2
        exit 2
      fi
      properties_file="$argument"
      ;;
  esac
done

trim() {
  local value="$1"
  value="${value#"${value%%[![:space:]]*}"}"
  value="${value%"${value##*[![:space:]]}"}"
  printf '%s' "$value"
}

credential="$(trim "${TMDB_API_KEY:-}")"
if [[ -z "$credential" && -f "$properties_file" ]]; then
  credential="$(awk '
    /^[[:space:]]*#/ { next }
    /^[[:space:]]*TMDB_API_KEY[[:space:]]*=/ {
      separator = index($0, "=")
      value = substr($0, separator + 1)
      sub(/\r$/, "", value)
      gsub(/^[[:space:]]+|[[:space:]]+$/, "", value)
      if (length(value) > 0) {
        print value
        exit
      }
    }
  ' "$properties_file")"
fi

if [[ -z "$credential" ]]; then
  cat >&2 <<'MESSAGE'
Missing the shared TMDB application credential.
Set the GitHub Actions secret TMDB_API_KEY, or include a non-empty
TMDB_API_KEY property in NUVIO_LOCAL_PROPERTIES_BASE64. This is the
Nuvio app credential; users must not be required to provide personal keys.
MESSAGE
  exit 1
fi

if [[ "${GITHUB_ACTIONS:-}" == "true" ]]; then
  printf '::add-mask::%s\n' "$credential"
fi

if [[ "$verify_auth" != true ]]; then
  printf 'TMDB application credential detected.\n'
  exit 0
fi

if [[ "$credential" =~ ^[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+$ ]]; then
  if ! status="$(curl --silent --show-error --output /dev/null --write-out '%{http_code}' \
    --connect-timeout 10 --max-time 30 --retry 2 --retry-all-errors \
    --header "Authorization: Bearer $credential" \
    'https://api.themoviedb.org/3/configuration')"; then
    printf 'Unable to reach TMDB to validate the shared application credential.\n' >&2
    exit 1
  fi
else
  if ! status="$(curl --silent --show-error --output /dev/null --write-out '%{http_code}' \
    --connect-timeout 10 --max-time 30 --retry 2 --retry-all-errors \
    --get --data-urlencode "api_key=$credential" \
    'https://api.themoviedb.org/3/configuration')"; then
    printf 'Unable to reach TMDB to validate the shared application credential.\n' >&2
    exit 1
  fi
fi

if [[ "$status" != 200 ]]; then
  printf 'TMDB rejected the shared application credential (HTTP %s). Check the configured secret.\n' \
    "${status:-unknown}" >&2
  exit 1
fi

printf 'TMDB accepted the shared application credential.\n'
