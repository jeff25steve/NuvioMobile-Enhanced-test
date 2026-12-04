#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_DIR="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
VALIDATOR="$REPO_DIR/scripts/media3/validate-aar-provenance.py"
MANIFEST="$REPO_DIR/tools/media3/manifest/1.11.1.json"
FFMPEG_BUILDER="$REPO_DIR/tools/media3/build-ffmpeg-6.0.sh"
TEMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TEMP_DIR"' EXIT HUP INT TERM

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

command -v python3 >/dev/null 2>&1 || fail "python3 is required."
[ -f "$VALIDATOR" ] || fail "Provenance validator is missing."
[ -s "$MANIFEST" ] || fail "Media3 1.11.1 manifest is missing."
[ -s "$FFMPEG_BUILDER" ] || fail "Pinned FFmpeg native build script is missing."

# The native build script must be valid POSIX shell and must expand its
# parameter/environment variables rather than treating them as escaped text.
sh -n "$FFMPEG_BUILDER" || fail "FFmpeg native build script has invalid shell syntax."
python3 - "$FFMPEG_BUILDER" <<'PY'
import pathlib
import sys

source = pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")
if r"\${" in source:
    raise SystemExit("FAIL: FFmpeg build script contains escaped shell parameter expansions.")
for required in (
    'MEDIA3_ROOT="${1:-',
    'NDK_PATH="${ANDROID_NDK_HOME:-',
    'HOST_PLATFORM="${ANDROID_NDK_HOST:-',
):
    if required not in source:
        raise SystemExit(f"FAIL: FFmpeg build script is missing an active expansion: {required}")
print("PASS: FFmpeg native build script has active POSIX shell parameter expansions.")
PY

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
    lambda value: value["ffmpeg"]["required_apis"].remove("isAudioPathActive()"),
)
expect_rejected(
    "missing-nuvio-patch",
    lambda value: value["nuvio_common_extractor"]["patches"].pop(),
)
expect_rejected(
    "malformed-output-hash",
    lambda value: value["artifacts"][0].update(target_sha256="not-a-sha256"),
)
expect_rejected(
    "ffmpeg-native-source-mismatch",
    lambda value: value["ffmpeg"]["native_build"].update(source_commit="0" * 40),
)
expect_rejected(
    "ffmpeg-native-abi-mismatch",
    lambda value: value["ffmpeg"]["native_build"].update(abis=["arm64-v8a"]),
)
print("PASS: provenance validator rejects ambiguous refs, unpinned native sources, incomplete AAR sets, missing FFmpeg APIs/patches, malformed hashes and inconsistent native build inputs.")
PY

python3 - "$MANIFEST" "$REPO_DIR/tools/media3/build-ffmpeg-6.0.sh" <<'PY'
import json
import pathlib
import sys

manifest = json.loads(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8"))
script = pathlib.Path(sys.argv[2]).read_text(encoding="utf-8")
ffmpeg = manifest["native_dependencies"]["ffmpeg"]
if f'FFMPEG_COMMIT="{ffmpeg["commit"]}"' not in script:
    raise SystemExit("FAIL: FFmpeg build script commit differs from the provenance manifest.")
if f'FFMPEG_VERSION="{ffmpeg["version"]}"' not in script:
    raise SystemExit("FAIL: FFmpeg build script version differs from the provenance manifest.")
if chr(92) + chr(36) + "{" in script:
    raise SystemExit("FAIL: FFmpeg build script contains escaped shell parameter expansions.")
print("PASS: FFmpeg build script pins match the manifest and shell variables remain expandable.")
PY

printf 'PASS: Media3 1.11.1 custom-AAR provenance and FFmpeg build-script contracts.\n'
