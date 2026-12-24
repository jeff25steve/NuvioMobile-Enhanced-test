#!/usr/bin/env bash
# Pin the official currently qualified Linux x64 Temurin release and SHA-256.
# Update these together with .github/actions/android-java27/action.yml when
# qualifying a newer GA Temurin 27 patch.
set -euo pipefail

if [[ $# != 1 || -z "$1" ]]; then
  echo "Usage: $0 destination.tar.gz" >&2
  exit 2
fi
if [[ "$(uname -s)" != Linux || "$(uname -m)" != x86_64 ]]; then
  echo 'The pinned Android JDK archive requires Linux x86_64.' >&2
  exit 2
fi

destination="$1"
archive_url='https://github.com/adoptium/temurin27-binaries/releases/download/jdk-27.0.1.1%2B4/OpenJDK27U-jdk_x64_linux_hotspot_27.0.1.1_4.tar.gz'
archive_sha256='005e57ee860978acfeeff1be2b30f770664fe2b941e9b803c61c76992086d107'
temporary="$(mktemp "${destination}.XXXXXX")"
trap 'rm -f -- "$temporary"' EXIT
curl --fail --silent --show-error --location \
  --proto '=https' --proto-redir '=https' \
  --retry 2 --retry-delay 2 --connect-timeout 15 --max-time 180 \
  --output "$temporary" "$archive_url"
printf '%s  %s\n' "$archive_sha256" "$temporary" | sha256sum --check --strict -
mv -f -- "$temporary" "$destination"
