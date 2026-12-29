#!/usr/bin/env bash
set -euo pipefail
SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
test -n "$SDK_ROOT"
[[ "$ANDROID_APP_NDK_VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
: "${GITHUB_ENV:?Expected GitHub Actions environment file}"
NDK_ROOT="$SDK_ROOT/ndk/$ANDROID_APP_NDK_VERSION"

is_valid_ndk() {
  [[ -s "$NDK_ROOT/source.properties" ]] &&
    grep -Fqx "Pkg.Revision = $ANDROID_APP_NDK_VERSION" "$NDK_ROOT/source.properties"
}

for attempt in 1 2 3; do
  if is_valid_ndk; then
    echo "Verified application NDK $ANDROID_APP_NDK_VERSION."
    break
  fi
  if ! sdkmanager --install "ndk;$ANDROID_APP_NDK_VERSION"; then
    echo "::warning::sdkmanager returned a non-zero status on NDK install attempt $attempt."
  fi
  if is_valid_ndk; then
    echo "Installed and verified application NDK $ANDROID_APP_NDK_VERSION."
    break
  fi

  echo "::warning::NDK install attempt $attempt failed; clearing incomplete download state."
  rm -rf "$NDK_ROOT"
  rm -rf "$SDK_ROOT/.downloadIntermediates" "$SDK_ROOT/.temp" "$SDK_ROOT/temp" "$SDK_ROOT/downloadIntermediates"
  if [[ "$attempt" -eq 3 ]]; then
    echo "::error::Could not install application NDK $ANDROID_APP_NDK_VERSION after 3 attempts."
    exit 1
  fi
  sleep 10
done

is_valid_ndk || {
  echo "::error::Application NDK $ANDROID_APP_NDK_VERSION is missing or incomplete."
  exit 1
}
{
  echo "ANDROID_NDK_HOME=$NDK_ROOT"
  echo "ANDROID_NDK_ROOT=$NDK_ROOT"
} >> "$GITHUB_ENV"
