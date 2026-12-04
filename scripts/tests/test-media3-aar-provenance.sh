#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_DIR="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
VALIDATOR="$REPO_DIR/scripts/media3/validate-aar-provenance.py"
MANIFEST="$REPO_DIR/tools/media3/manifest/1.11.1.json"
TEMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TEMP_DIR"' EXIT HUP INT TERM

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

command -v python3 >/dev/null 2>&1 || fail "python3 is required."
[ -f "$VALIDATOR" ] || fail "Provenance validator is missing."
[ -s "$MANIFEST" ] || fail "Media3 1.11.1 manifest is missing."

python3 "$VALIDATOR" "$MANIFEST" >/dev/null

python3 - "$VALIDATOR" "$MANIFEST" "$TEMP_DIR" <<'PY'
import copy
import json
import pathlib
import subprocess
import sys

validator = pathlib.Path(sys.argv[1])
manifest_path = pathlib.Path(sys.argv[2])
temp_dir = pathlib.Path(sys.argv[3])
baseline = json.loads(manifest_path.read_text(encoding="utf-8"))

def expect_rejected(name, mutate):
    candidate = copy.deepcopy(baseline)
    mutate(candidate)
    path = temp_dir / f"{name}.json"
    path.write_text(json.dumps(candidate), encoding="utf-8")
    result = subprocess.run(
        [sys.executable, str(validator), str(path)],
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode == 0:
        raise SystemExit(f"FAIL: validator accepted invalid fixture: {name}")

expect_rejected(
    "ambiguous-source-ref",
    lambda value: value["source"].update(commit="1.11.1"),
)
expect_rejected(
    "unpinned-dav1d",
    lambda value: value["native_dependencies"]["dav1d"].update(commit=None),
)
expect_rejected(
    "missing-artifact",
    lambda value: value["artifacts"].pop(),
)
expect_rejected(
    "missing-ffmpeg-contract",
    lambda value: value["ffmpeg"]["required_apis"].pop(),
)
expect_rejected(
    "missing-nuvio-patch",
    lambda value: value["nuvio_common_extractor"]["patches"].pop(),
)
expect_rejected(
    "malformed-output-hash",
    lambda value: value["artifacts"][0].update(target_sha256="not-a-sha256"),
)
print("PASS: provenance validator rejects ambiguous refs, unpinned native sources, incomplete AAR sets, missing FFmpeg APIs/patches and malformed artifact hashes.")
PY

printf 'PASS: Media3 1.11.1 custom-AAR provenance manifest and negative fixtures.\n'
