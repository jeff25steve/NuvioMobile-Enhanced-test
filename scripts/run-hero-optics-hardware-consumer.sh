#!/usr/bin/env bash
# Research consumer only. Run after the same-job standalone APK producer,
# on a disposable standard public GitHub runner's single API35 AVD.
# No artifact/cache upload, paid device farm, release, or production install.
set -euo pipefail

[[ "${GITHUB_ACTIONS:-}" == true && "${GITHUB_REPOSITORY:-}" == jeff25steve/NuvioMobile-Enhanced-test ]]
[[ "${RUNNER_ENVIRONMENT:-}" == github-hosted && "${RUNNER_OS:-}" == Linux ]]
[[ "$#" == 3 ]] || { echo "usage: $0 APK OUTPUT_METADATA SHA256" >&2; exit 2; }
[[ ! -L "$1" && ! -L "$2" ]]
apk="$(realpath -e -- "$1")"
metadata="$(realpath -e -- "$2")"
expected_sha="$3"
[[ "$expected_sha" =~ ^[0-9a-f]{64}$ && -f "$apk" && -f "$metadata" ]]
[[ "$(sha256sum "$apk" | awk '{print $1}')" == "$expected_sha" ]]
pkg=com.nuvio.herooptics.research
activity=com.nuvio.app.features.home.components.HomeHeroHardwareFixtureActivity
testcase='com.nuvio.app.features.home.components.HomeHeroHardwareWindowEvidenceTest#firstSubmittedHardwareFramesRetainAndRefractActualHero'
runner=androidx.test.runner.AndroidJUnitRunner
serial=emulator-5554
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:?SDK root required}}"
adb="$sdk/platform-tools/adb"
analyzer="$sdk/cmdline-tools/22.0/bin/apkanalyzer"
signer="$sdk/build-tools/37.0.0/apksigner"
[[ -x "$adb" && -x "$analyzer" && -x "$signer" ]]
tmp="$(mktemp -d "${RUNNER_TEMP:?runner temp required}/hero-optics-consumer.XXXXXXXX")"
installed=false
cleanup() {
  if [[ "$installed" == true ]]; then
    timeout --kill-after=1s 15s "$adb" -s "$serial" uninstall "$pkg" || true
  fi
  rm -rf -- "$tmp"
}
trap cleanup EXIT

echo "HERO-HARDWARE CHECKPOINT producer-apk sha256=$expected_sha"
# AGP's actual single final APK listing, not a guessed output filename.
python3 -E - "$metadata" "$apk" "$pkg" <<'PYMETA'
import json, pathlib, sys
metadata, apk, package = sys.argv[1:]
p = pathlib.Path(metadata)
raw = p.read_bytes()
def require(condition, message):
    if not condition:
        raise SystemExit("HOLD: " + message)
require(len(raw) <= 1024 * 1024, "APK metadata exceeds bound")
m = json.loads(raw)
require(m["artifactType"]["type"] == "APK" and m["applicationId"] == package,
        "unexpected producer APK type/package")
elements = m["elements"]
require(len(elements) == 1, "multiple APK outputs")
entry = elements[0]
require(entry["type"] == "SINGLE" and not entry["filters"], "not one unsplit APK")
output = entry["outputFile"]
require(pathlib.PurePath(output).name == output, "output name not a basename")
require((p.parent / output).resolve(strict=True) == pathlib.Path(apk),
        "metadata does not identify this exact APK")
print("HERO-HARDWARE CHECKPOINT single APK metadata package=" + package)
PYMETA
"$signer" verify --print-certs "$apk" | tee "$tmp/signature.txt"
grep -Fx 'Signer #1 certificate DN: CN=Android Debug, O=Android, C=US' "$tmp/signature.txt" >/dev/null
test "$(grep -c '^Signer #[0-9][0-9]* certificate DN:' "$tmp/signature.txt")" -eq 1
"$analyzer" manifest print "$apk" > "$tmp/manifest.xml"
python3 scripts/validate-hero-optics-hardware-admission.py manifest \
  --file "$tmp/manifest.xml" --package "$pkg" --activity "$activity"
"$analyzer" manifest permissions "$apk"
echo "HERO-HARDWARE CHECKPOINT apk-manifest-admitted"

# The runner must contain exactly the new emulator, never a user's device.
devices="$(timeout --kill-after=1s 10s "$adb" devices)"
[[ "$(printf '%s\n' "$devices" | awk 'NR > 1 && NF > 0 {print $1 ":" $2}')" == "$serial:device" ]]
[[ "$(timeout --kill-after=1s 10s "$adb" -s "$serial" shell getprop ro.build.version.sdk | tr -d '\r')" == 35 ]]
qemu_kernel="$(timeout --kill-after=1s 10s "$adb" -s "$serial" shell getprop ro.kernel.qemu | tr -d '\r')"
qemu_boot="$(timeout --kill-after=1s 10s "$adb" -s "$serial" shell getprop ro.boot.qemu | tr -d '\r')"
[[ "$qemu_kernel" == 1 || "$qemu_boot" == 1 ]]
[[ "$(timeout --kill-after=1s 10s "$adb" -s "$serial" shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]
timeout --kill-after=1s 10s "$adb" -s "$serial" shell getprop ro.build.fingerprint
timeout --kill-after=1s 10s "$adb" -s "$serial" shell wm size
timeout --kill-after=1s 10s "$adb" -s "$serial" shell wm density
test "$(timeout --kill-after=1s 10s "$adb" -s "$serial" shell wm density | tr -d '\r' | tail -n 1 | awk '{print $NF}')" -eq 480
packages="$(timeout --kill-after=1s 10s "$adb" -s "$serial" shell pm list packages | tr -d '\r')"
if printf '%s\n' "$packages" | grep -Fx "package:$pkg"; then
  echo 'HOLD: research package is already installed; no stale data allowed' >&2
  exit 1
fi
echo "HERO-HARDWARE CHECKPOINT disposable-api35-admitted"
timeout --kill-after=1s 120s "$adb" -s "$serial" install -t "$apk"
installed=true
timeout --kill-after=1s 10s "$adb" -s "$serial" shell pm list instrumentation | tr -d '\r' | grep -Fx "instrumentation:$pkg/$runner (target=$pkg)"
device_path="$(timeout --kill-after=1s 10s "$adb" -s "$serial" shell pm path "$pkg" | tr -d '\r')"
[[ "$device_path" =~ ^package:/data/app/[A-Za-z0-9._~+/=-]+/base[.]apk$ ]]
device_path="${device_path#package:}"
device_sha="$(timeout --kill-after=1s 30s "$adb" -s "$serial" shell sha256sum "$device_path" | awk '{print $1}')"
[[ "$device_sha" == "$expected_sha" ]]
echo "HERO-HARDWARE CHECKPOINT installed-exact-apk sha256=$device_sha"

# Preserve actual runner output regardless of failure; never count adb's
# process exit status alone as a passing test.
set +e
timeout --kill-after=5s 180s "$adb" -s "$serial" shell am instrument -w -r \
  -e class "$testcase" "$pkg/$runner" 2>&1 | head -c 2097153 | tee "$tmp/instrumentation.txt"
pipeline=("${PIPESTATUS[@]}")
set -e
runner_ok=false
if [[ "${pipeline[0]}" == 0 && "${pipeline[1]}" == 0 && "${pipeline[2]}" == 0 ]] &&
  [[ "$(stat -c %s "$tmp/instrumentation.txt")" -le 2097152 ]] &&
  python3 scripts/validate-hero-optics-hardware-admission.py result \
    --file "$tmp/instrumentation.txt" --test "$testcase"; then
  runner_ok=true
fi
echo "HERO-HARDWARE CHECKPOINT runner-complete adb_status=${pipeline[0]} bounded_reader_status=${pipeline[1]} recorder_status=${pipeline[2]} parsed_pass=$runner_ok"

# Bounded synthetic evidence only, from known private app files. No tar,
# arbitrary paths, real-media screenshot or artifact/storage upload.
names=(zero.png first-positive.png next-real-frame.png fresh-positive.png
       positive-to-positive.png fresh-max.png zero-restored.png positive-reenabled.png
       preview-master-off-zero.png preview-master-off-positive.png preview-master-off-fresh.png trace.txt)
all_evidence=true
total=0
for name in "${names[@]}"; do
  path="files/hero-window-evidence/$name"
  if ! size="$(
    timeout --kill-after=1s 10s "$adb" -s "$serial" shell run-as "$pkg" stat -c %s "$path" | tr -d '\r'
  )" || [[ ! "$size" =~ ^[1-9][0-9]{0,5}$ ]] || (( size > 196608 || total + size > 1048576 )); then
    echo "HERO-HARDWARE EVIDENCE_MISSING_OR_OVERSIZE $name"
    all_evidence=false
    continue
  fi
  if ! device_digest="$(
    timeout --kill-after=1s 15s "$adb" -s "$serial" shell run-as "$pkg" sha256sum "$path" |
      tr -d '\r' | awk '{print $1}'
  )" || [[ ! "$device_digest" =~ ^[0-9a-f]{64}$ ]]; then
    echo "HERO-HARDWARE EVIDENCE_DEVICE_DIGEST_FAILED $name"
    all_evidence=false
    continue
  fi
  if ! timeout --kill-after=1s 15s "$adb" -s "$serial" exec-out run-as "$pkg" cat "$path" |
    head -c $((size + 1)) > "$tmp/$name" ||
    [[ "$(stat -c %s "$tmp/$name")" != "$size" ]]; then
    echo "HERO-HARDWARE EVIDENCE_READ_FAILED $name"
    all_evidence=false
    continue
  fi
  if [[ "$name" == *.png ]] && [[ "$(od -An -tx1 -N8 "$tmp/$name" | tr -d ' \n')" != 89504e470d0a1a0a ]]; then
    echo "HERO-HARDWARE EVIDENCE_NOT_PNG $name"
    all_evidence=false
    continue
  fi
  digest="$(sha256sum "$tmp/$name" | awk '{print $1}')"
  if [[ "$digest" != "$device_digest" ]]; then
    echo "HERO-HARDWARE EVIDENCE_TRANSFER_DIGEST_MISMATCH $name"
    all_evidence=false
    continue
  fi
  total=$((total + size))
  echo "HERO-HARDWARE EVIDENCE_BEGIN name=$name size=$size sha256=$digest encoding=base64"
  base64 -w 76 "$tmp/$name"
  echo "HERO-HARDWARE EVIDENCE_END name=$name"
done
# Trace is part of the actual test evidence. Require one exact named
# frame per expected PNG in generation order, and no unrelated/duplicate line.
if ! python3 -E - "$tmp/trace.txt" <<'PYTRACE'
import pathlib, re, sys
expected = ["zero", "first-positive", "next-real-frame", "fresh-positive",
            "positive-to-positive", "fresh-max", "zero-restored", "positive-reenabled",
            "preview-master-off-zero", "preview-master-off-positive", "preview-master-off-fresh"]
p = pathlib.Path(sys.argv[1])
if not p.is_file():
    raise SystemExit("HOLD: missing trace")
lines = p.read_text(encoding="utf-8").splitlines()
labels = []
for generation, line in enumerate(lines):
    # Remaining fields witness root draw and marker; parse the generation
    # without interpreting mutable timestamps or inventing a pixel threshold.
    m = re.match(r"^HERO-WINDOW ([a-z0-9-]+) recipe=Recipe\(generation=([0-9]+), ", line)
    if m is None or int(m.group(2)) != generation:
        raise SystemExit("HOLD: malformed/unordered trace")
    labels.append(m.group(1))
if labels != expected:
    raise SystemExit("HOLD: exact trace frame identities missing/duplicated")
print("HERO-HARDWARE CHECKPOINT trace-identities=" + str(len(labels)))
PYTRACE
then
  all_evidence=false
fi
echo "HERO-HARDWARE CHECKPOINT evidence-complete bytes=$total complete=$all_evidence runner_pass=$runner_ok"
[[ "$runner_ok" == true && "$all_evidence" == true ]]
