#!/usr/bin/env bash
set -Eeuo pipefail
[[ $# -eq 4 || ( $# -eq 5 && "$5" == --startup-comparison ) ]] || { echo "Usage: collector SOURCE DESTINATION MARKER FLAVOR [--startup-comparison]" >&2; exit 2; }
comparison_mode="${5:-}"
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
      if [[ "$comparison_mode" == --startup-comparison ]]; then
        if ! python3 "$validator" --startup-comparison "$source_file" | tee "$staging/startup-comparison-integrity.txt"; then
          echo "Rejected incomplete or inconsistent startup comparison report: $source_file" >&2; exit 1
        fi
      elif ! python3 "$validator" "$source_file"; then
        echo "Rejected incomplete or inconsistent Macrobenchmark report: $source_file" >&2; exit 1
      fi
      # AndroidX records one PerfettoTrace output per measured iteration.
      # Require every report reference to resolve to a fresh, non-empty file
      # collected in this same device/flavor directory; an unrelated trace must
      # never make a report with missing profiler output look complete.
      if ! python3 - "$source_file" "$variant_root" "${result_files[@]}" <<'PY'
import json
import pathlib
import sys

report = pathlib.Path(sys.argv[1]).resolve(strict=True)
variant_root = pathlib.Path(sys.argv[2]).resolve(strict=True)
fresh_files = {pathlib.Path(item).resolve(strict=True) for item in sys.argv[3:]}
try:
    report.relative_to(variant_root)
except ValueError:
    raise SystemExit("benchmark report escaped its selected flavor output directory")

data = json.loads(report.read_text(encoding="utf-8"))
used_references = set()
for benchmark in data["benchmarks"]:
    name = benchmark["name"]
    repeats = benchmark.get("repeatIterations")
    if not isinstance(repeats, int) or isinstance(repeats, bool) or repeats <= 0:
        raise SystemExit(f"{name}: repeatIterations must be a positive integer")
    outputs = benchmark.get("profilerOutputs")
    if not isinstance(outputs, list):
        raise SystemExit(f"{name}: profilerOutputs is missing; trace provenance is incomplete")
    perfetto = [item for item in outputs if item.get("type") == "PerfettoTrace"]
    if len(perfetto) != repeats:
        raise SystemExit(
            f"{name}: expected {repeats} PerfettoTrace references for measured iterations, found {len(perfetto)}"
        )
    for output in perfetto:
        filename = output["filename"]
        trace = (report.parent / filename).resolve(strict=True)
        try:
            trace.relative_to(variant_root)
        except ValueError:
            raise SystemExit(f"{name}: trace reference escapes the selected flavor directory: {filename}")
        if trace in used_references:
            raise SystemExit(f"{name}: duplicate trace file reference: {filename}")
        used_references.add(trace)
        if trace not in fresh_files:
            raise SystemExit(f"{name}: referenced trace was not produced in this run: {filename}")
        if not trace.is_file() or trace.stat().st_size == 0:
            raise SystemExit(f"{name}: referenced trace is missing or empty: {filename}")
print(f"Verified {len(used_references)} fresh per-iteration Perfetto traces against {report.name}.")
PY
      then
        echo "Rejected Macrobenchmark report with missing, stale, duplicate or uncollected trace references: $source_file" >&2; exit 1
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
