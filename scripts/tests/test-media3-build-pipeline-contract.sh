#!/bin/sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_DIR="$(CDPATH= cd -- "$SCRIPT_DIR/../.." && pwd)"
MANIFEST="$REPO_DIR/tools/media3/manifest/1.11.1.json"
VALIDATOR="$REPO_DIR/scripts/media3/validate-aar-provenance.py"
PREPARE="$REPO_DIR/tools/media3/prepare-native-dependencies.sh"
BUILDER="$REPO_DIR/tools/media3/build-aar-family.sh"
WORKFLOW="$REPO_DIR/.github/workflows/build-media3-custom-aars.yml"

fail() {
    printf 'FAIL: %s\n' "$1" >&2
    exit 1
}

for file in "$MANIFEST" "$VALIDATOR" "$PREPARE" "$BUILDER" "$WORKFLOW"; do
    [ -s "$file" ] || fail "Required Media3 build-pipeline file is missing or empty: $file"
done

command -v python3 >/dev/null 2>&1 || fail "python3 is required."
python3 "$VALIDATOR" "$MANIFEST" >/dev/null
sh -n "$PREPARE" || fail "Native dependency preparation script has invalid POSIX shell syntax."
sh -n "$BUILDER" || fail "AAR family build script has invalid POSIX shell syntax."

python3 - "$MANIFEST" "$PREPARE" "$BUILDER" "$WORKFLOW" <<'PY'
import json
import pathlib
import re
import sys

manifest_path, prepare_path, builder_path, workflow_path = map(pathlib.Path, sys.argv[1:])
manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
prepare = prepare_path.read_text(encoding="utf-8")
builder = builder_path.read_text(encoding="utf-8")
workflow = workflow_path.read_text(encoding="utf-8")

source_commit = manifest["source"]["commit"]
if source_commit not in builder:
    raise SystemExit("FAIL: AAR builder does not pin the reviewed Media3 source commit.")

required_tasks = {
    artifact["build_task"]
    for artifact in manifest["artifacts"]
}
for task in required_tasks:
    if task not in builder:
        raise SystemExit(f"FAIL: AAR builder omits required Gradle task {task}.")

for name, dependency in manifest["native_dependencies"].items():
    if dependency["commit"] not in prepare:
        raise SystemExit(f"FAIL: native dependency {name} is not pinned in the preparation script.")

for required in (
    "build_dav1d.sh",
    "build-ffmpeg-6.0.sh",
    "libmpegh",
    "git checkout --detach",
):
    if required not in prepare and required not in builder:
        raise SystemExit(f"FAIL: native build pipeline is missing required step: {required}")

if "composeApp/libs" in builder:
    raise SystemExit("FAIL: AAR builder must not replace the app's committed AARs.")
if "workflow_dispatch:" not in workflow:
    raise SystemExit("FAIL: custom AAR workflow must be manually dispatchable.")
if re.search(r"^\s*(push|pull_request|schedule):", workflow, re.MULTILINE):
    raise SystemExit("FAIL: custom AAR workflow must not have automatic triggers.")
if "actions/upload-artifact" not in workflow:
    raise SystemExit("FAIL: manual workflow must publish the staged AAR family as an artifact.")

print("PASS: seven-module source pins, native dependency pins, isolated outputs and manual-only workflow contract.")
PY

printf 'PASS: Media3 1.11.1 build-pipeline static contract. No Gradle task or native build was run.\n'
