#!/usr/bin/env bash
set -euo pipefail

cargo_ndk="${CARGO_HOME:-$HOME/.cargo}/bin/cargo-ndk"
valid_tool() {
    local version
    # cargo-ndk rejects direct execution. Exercise the same dispatch as Gradle.
    [[ -x "$cargo_ndk" ]] &&
        version=$(cargo ndk --version) &&
        [[ "$version" == "cargo-ndk 4.1.2" ]]
}

if valid_tool; then
    echo "Reusing cargo-ndk 4.1.2"
    exit 0
fi
if [[ -e "$cargo_ndk" ]]; then
    cargo install cargo-ndk --version 4.1.2 --locked --force
else
    cargo install cargo-ndk --version 4.1.2 --locked
fi
valid_tool || { echo "cargo-ndk 4.1.2 verification failed" >&2; exit 1; }
