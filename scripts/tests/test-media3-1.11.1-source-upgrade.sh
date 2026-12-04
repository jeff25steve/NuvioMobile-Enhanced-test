#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"

sh "$SCRIPT_DIR/test-media3-aar-provenance.sh"
sh "$SCRIPT_DIR/test-media3-mp4-prefetch-patch.sh"
sh "$SCRIPT_DIR/test-media3-build-pipeline-contract.sh"

printf 'PASS: static Media3 1.11.1 source-upgrade contracts. No Gradle task or build was run.\n'
