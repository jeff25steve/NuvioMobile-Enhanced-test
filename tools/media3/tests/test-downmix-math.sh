#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_DIR="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
SOURCE="$SCRIPT_DIR/downmix_math_test.cc"
COMPILER="${CXX:-c++}"
TEMP_DIR="$(mktemp -d)"
cleanup() { rm -rf "$TEMP_DIR"; }
trap cleanup EXIT
trap 'exit 1' HUP INT TERM

command -v "$COMPILER" >/dev/null 2>&1 || {
    printf 'FAIL: C++ compiler not found: %s\n' "$COMPILER" >&2
    exit 1
}

"$COMPILER" -std=c++11 -Wall -Wextra -Werror -pedantic \
    "$SOURCE" -o "$TEMP_DIR/downmix_math_test"
"$TEMP_DIR/downmix_math_test"

OUTPUT_BUFFER_SOURCE="$SCRIPT_DIR/ffmpeg_output_buffer_test.cc"
"$COMPILER" -std=c++11 -Wall -Wextra -Werror -pedantic \
    "$OUTPUT_BUFFER_SOURCE" -o "$TEMP_DIR/ffmpeg_output_buffer_test"
"$TEMP_DIR/ffmpeg_output_buffer_test"
