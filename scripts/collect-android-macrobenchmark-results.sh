#!/usr/bin/env bash
set -Eeuo pipefail
[[ $# -eq 4 ]] || { echo "Usage: collector SOURCE DESTINATION MARKER FLAVOR" >&2; exit 2; }
source_root="$(cd "$1" && pwd)"
destination="$2"
marker="$3"
flavor="$4"
[[ -f "$marker" ]] || { echo "Missing freshness marker: $marker" >&2; exit 1; }
command -v python3 >/dev/null 2>&1 || { echo "python3 is required to validate Macrobenchmark JSON reports." >&2; exit 1; }
validator="$(dirname "$(realpath "$0")")/validate-android-macrobenchmark-json.py"
[[ -s "$validator" ]] || { echo "Missing AndroidX Macrobenchmark JSON validator: $validator" >&2; exit 1; }
[[ "$flavor" == full || "$flavor" == playstore ]] || { echo "Unsupported flavor: $flavor" >&2; exit 1; }
[[ ! -e "$destination" ]] || { echo "Refusing to overwrite existing benchmark results: $destination" >&2; exit 1; }
variant_dir="${flavor}BenchmarkReleaseAndroidTest"
variant_root="$source_root/$variant_dir"
[[ -d "$variant_root" ]] || { echo "Missing AndroidX output for $flavor: $variant_root" >&2; exit 1; }
mapfile -d "" -t result_files < <(find "$variant_root" -type f -newer "$marker" \( -name "*benchmarkData.json" -o -name "*.trace" -o -name "*.perfetto-trace" \) -print0)
json_count=0
trace_count=0
mkdir -p "$(dirname "$destination")"
staging="$(mktemp -d "${destination}.staging.XXXXXX")"
cleanup() { if [[ -n "${staging:-}" && -d "$staging" ]]; then rm -rf "$staging"; fi; }
trap cleanup EXIT
manifest="$staging/copied-results.txt"
: > "$manifest"
for source_file in "${result_files[@]}"; do
  [[ -s "$source_file" ]] || { echo "Empty Macrobenchmark result: $source_file" >&2; exit 1; }
  case "$source_file" in
    *benchmarkData.json)
      if ! python3 "$validator" "$source_file"; then
        echo "Rejected incomplete or inconsistent Macrobenchmark report: $source_file" >&2; exit 1
      fi
      json_count=$((json_count + 1));;
    *.trace|*.perfetto-trace) trace_count=$((trace_count + 1));;
  esac
  relative_path="${source_file#"$source_root"/}"
  target="$staging/$relative_path"
  mkdir -p "$(dirname "$target")"
  cp -p "$source_file" "$target"
  byte_count="$(wc -c < "$target" | tr -d " ")"
  sha256="$(python3 - "$target" <<'PY'
import hashlib
import sys

digest = hashlib.sha256()
with open(sys.argv[1], "rb") as copied:
    for chunk in iter(lambda: copied.read(1024 * 1024), b""):
        digest.update(chunk)
print(digest.hexdigest())
PY
)"
  [[ "$sha256" =~ ^[0-9a-f]{64}$ ]] || { echo "Could not calculate SHA-256 for copied result: $relative_path" >&2; exit 1; }
  printf "%s\t%s bytes\tsha256:%s\n" "$relative_path" "$byte_count" "$sha256" >> "$manifest"
done
[[ "$json_count" -eq 1 ]] || { echo "Expected exactly one fresh benchmarkData.json for $flavor; found $json_count." >&2; exit 1; }
[[ "$trace_count" -gt 0 ]] || { echo "No fresh Macrobenchmark traces for $flavor." >&2; exit 1; }
mv "$staging" "$destination"
staging=""
trap - EXIT
printf "Preserved %s: one JSON report and %s trace file(s).\n" "$flavor" "$trace_count"
