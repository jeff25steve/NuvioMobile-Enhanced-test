#!/usr/bin/env python3
"""Compare local Full benchmarkRelease builds or verify and replay a capture."""
import argparse
import json
import math
import os
import selectors
import shutil
import tempfile
from pathlib import Path
import random
import re
import runpy
import secrets
from statistics import median
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import zipfile

from decision import BUDGET, LOOKS, SPENDING, decide
from evidence import (CLASS, ROOT, TEST, digest, observation, require, validator,
                      make_timing_record, read_timing_record, read_evidence_bytes)

manifest = runpy.run_path(str(ROOT / "scripts/ci/verify-sentry-environment.py"))
apk_manifest = manifest["apk_manifest"]
APP = "com.nuvio.media.benchmark"
RUNNER = TEST + "/androidx.test.runner.AndroidJUnitRunner"
PROTOCOL = {"version": 2, "budgets": BUDGET, "looks": list(LOOKS), "alphaPerThousand": list(SPENDING.values())}


MAX_COMMAND_BYTES = 2 * 1024 * 1024
MAX_RECORD_BYTES = 1024 * 1024
MAX_REPORT_BYTES = 16 * 1024 * 1024
MAX_TRACE_BYTES = 240 * 1024 * 1024
MAX_SLOT_BYTES = MAX_REPORT_BYTES + MAX_TRACE_BYTES
RESERVE_BYTES = 256 * 1024 * 1024
MAX_SESSION_SECONDS = 4 * 60 * 60
HEX_SHA = re.compile(r"[0-9a-f]{64}")
SAFE_FILE = re.compile(r"[A-Za-z0-9][A-Za-z0-9._-]{0,255}")
BOOT_ID = re.compile(r"[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")
MEDIA = f"/sdcard/Android/media/{TEST}"


class CommandFailure(ValueError):
    """Bounded private output; never include command args or stdout in error text."""
    def __init__(self, tool, output=b""):
        super().__init__(f"{tool} failed, exceeded its output limit, or timed out")
        self.output = output


def command(*args, stdin=None, output_file=None, max_output=MAX_COMMAND_BYTES):
    # POSIX host shell workflow. Read incrementally rather than unbounded capture_output.
    # A timeout only stops the local client; the device-side command may still run.
    require(0 < max_output <= MAX_TRACE_BYTES, "invalid command output limit")
    data = bytearray()
    tool = Path(args[0]).name
    deadline = time.monotonic() + 300
    with tempfile.TemporaryFile() as incoming:
        if stdin is not None:
            raw = stdin.encode("utf-8")
            require(len(raw) <= MAX_COMMAND_BYTES, "oversized command input")
            incoming.write(raw)
            incoming.seek(0)
        target = output_file.open("xb") if output_file is not None else None
        try:
            with subprocess.Popen(args, stdin=incoming, stdout=subprocess.PIPE,
                                  stderr=subprocess.DEVNULL) as process:
                try:
                    with selectors.DefaultSelector() as selector:
                        selector.register(process.stdout, selectors.EVENT_READ)
                        size = 0
                        while True:
                            remaining = deadline - time.monotonic()
                            if remaining <= 0 or not selector.select(remaining):
                                raise CommandFailure(tool, bytes(data))
                            chunk = os.read(process.stdout.fileno(), min(65536, max_output + 1 - size))
                            if not chunk:
                                break
                            size += len(chunk)
                            if size > max_output:
                                raise CommandFailure(tool, bytes(data))
                            if target is None:
                                data.extend(chunk)
                            else:
                                target.write(chunk)
                    remaining = deadline - time.monotonic()
                    if remaining <= 0 or process.wait(timeout=remaining) != 0:
                        raise CommandFailure(tool, bytes(data))
                except BaseException:
                    if process.poll() is None:
                        process.kill()
                    process.wait()
                    raise
        except subprocess.TimeoutExpired:
            raise CommandFailure(tool, bytes(data)) from None
        finally:
            if target is not None:
                target.close()
    if output_file is None:
        try:
            return bytes(data).decode("utf-8").strip()
        except UnicodeDecodeError:
            raise CommandFailure(tool) from None
    return ""


def signer(apk):
    certs = command("apksigner", "verify", "--verbose", "--print-certs", apk)
    counts = re.findall(r"^Number of signers: (\d+)$", certs, re.MULTILINE)
    digests = re.findall(r"^(?:Signer .*|V[0-9]+(?:[.][0-9]+)? Signer:.*) certificate SHA-256 digest:\s*(\S+)$",
                         certs, re.MULTILINE)
    require(counts == ["1"] and digests and all(HEX_SHA.fullmatch(x.lower()) for x in digests)
            and len({x.lower() for x in digests}) == 1, "expected one exact APK signer")
    return digests[0].lower()


def package_min_sdk(package):
    android = manifest["ANDROID"]
    sdks = package.findall("uses-sdk")
    require(len(sdks) == 1, "missing or ambiguous APK SDK")
    value = sdks[0].get(android + "minSdkVersion")
    require(value is not None and value.isascii() and value.isdecimal() and 1 <= int(value) <= 1000,
            "unknown minimum SDK")
    require(sdks[0].get(android + "maxSdkVersion") is None, "unsupported maximum SDK constraint")
    return int(value)


def version_code(package):
    android = manifest["ANDROID"]
    code = package.get(android + "versionCode")
    major = package.get(android + "versionCodeMajor", "0")
    require(code is not None and code.isascii() and code.isdecimal() and len(code) <= 10
            and major.isascii() and major.isdecimal() and len(major) <= 10
            and 1 <= int(code) <= 2147483647 and 0 <= int(major) <= 2147483647,
            "unknown APK version")
    return int(major), int(code)


def apks(base, candidate):
    """Treat APK bytes as the experimental treatment. Never re-sign a build."""
    files, hashes, signers, versions, minimum_api = {}, {}, set(), set(), 34
    for arm, tree in (("A", base), ("B", candidate), ("test", candidate)):
        module = "baselineProfile" if arm == "test" else "androidApp"
        outputs = tree / module / "build/outputs"
        matches = list((outputs / "apk/full/benchmarkRelease").rglob("*.apk"))
        require(len(matches) == 1 and not matches[0].is_symlink(), f"expected one {arm} Full APK")
        apk = matches[0].resolve()
        hashes[arm] = digest(apk)
        signers.add(signer(apk))
        xml = apk_manifest(apk)
        require(xml and len(xml) <= 2 * 1024 * 1024, "cannot inspect bounded APK manifest")
        package = ET.fromstring(xml)
        require(package.tag == "manifest" and package.get(manifest["ANDROID"] + "sharedUserId") is None
                and package.get(manifest["ANDROID"] + "sharedUserMaxSdkVersion") is None,
                "APK has ambiguous or shared user identity")
        minimum_api = max(minimum_api, package_min_sdk(package))
        if arm == "test":
            require(package.get("package") == TEST, "unexpected test package")
            instruments = package.findall("instrumentation")
            require(len(instruments) == 1
                    and instruments[0].get(manifest["ANDROID"] + "targetPackage") == TEST
                    and instruments[0].get(manifest["ANDROID"] + "name") == RUNNER.split("/")[1],
                    "unexpected instrumentation runner or target")
            with zipfile.ZipFile(apk) as archive:
                abis = {f.split("/")[1] for f in archive.namelist() if f.startswith("lib/") and not f.endswith("/")}
                require(not abis or "arm64-v8a" in abis, "test APK has no ARM64 native code")
        else:
            require(manifest["verify"](xml, "benchmark", benchmark_app=True), "unsafe app manifest")
            versions.add(version_code(package))
            mapping = outputs / "mapping/fullBenchmarkRelease"
            proof = [mapping / name for name in ("mapping.txt", "mapping.txt.zst")
                     if (mapping / name).is_file()]
            require(len(proof) == 1 and not proof[0].is_symlink() and proof[0].stat().st_size,
                    "missing or ambiguous Full R8 mapping")
            with zipfile.ZipFile(apk) as archive:
                abis = {f.split("/")[1] for f in archive.namelist() if f.startswith("lib/") and not f.endswith("/")}
                require(abis == {"arm64-v8a"}, "expected ARM64 only")
                profiles = [f for f in archive.infolist() if f.filename == "assets/dexopt/baseline.prof"]
                require(len(profiles) == 1 and 0 < profiles[0].file_size < 1572864, "invalid baseline profile")
            command("bash", ROOT / "tools/media3/official-exoplayer/verify-apk-notices.sh", apk)
        require(digest(apk) == hashes[arm], "APK changed during verification")
        files[arm] = apk
    require(len(versions) == 1 and len(signers) == 1, "use the same version code and local debug key")
    return files, hashes, minimum_api


def phone(expected_serial):
    require(isinstance(expected_serial, str) and re.fullmatch(r"[A-Za-z0-9._:-]{1,128}", expected_serial)
            and expected_serial != "unknown", "supply the intended authorized device serial")
    devices = command("adb", "devices", "-l").splitlines()[1:]
    require(len(devices) == 1 and len(devices[0].split()) >= 2
            and devices[0].split()[:2] == [expected_serial, "device"], "connect only the intended authorized phone")
    transports = re.findall(r"\btransport_id:(\d+)\b", devices[0])
    require(len(transports) == 1 and int(transports[0]) > 0, "ADB transport unavailable")
    prefix = ("adb", "-t", transports[0])

    def identity():
        return (command(*prefix, "get-serialno"),
                command(*prefix, "shell", "cat", "/proc/sys/kernel/random/boot_id"),
                command(*prefix, "shell", "am", "get-current-user"))

    serial, boot, user = identity()
    require(serial == expected_serial and BOOT_ID.fullmatch(boot) and user == "0",
            "cannot pin device boot and active owner user identity")

    def pinned(*args, **kwargs):
        # A transport is scoped to an ADB server. Revalidate serial and boot in case a
        # server restarted or a connection was replaced. No serial/boot in artifacts.
        require(identity() == (serial, boot, user), "ADB device identity changed")
        result = command(*prefix, *args, **kwargs)
        require(identity() == (serial, boot, user), "ADB device identity changed")
        return result

    return pinned


def device(adb):
    def prop(name):
        return adb("shell", "getprop", name)
    sdk = prop("ro.build.version.sdk")
    require(sdk.isascii() and sdk.isdecimal() and len(sdk) <= 4, "unknown device API")
    api = int(sdk)
    require(api >= 34 and prop("ro.product.cpu.abi") == "arm64-v8a"
            and prop("ro.kernel.qemu") in ("", "0") and prop("sys.boot_completed") == "1"
            and prop("ro.hardware") not in ("", "ranchu", "goldfish", "qemu"),
            "requires a booted physical ARM64 device on API 34+")
    fingerprint = prop("ro.build.fingerprint")
    require(fingerprint and len(fingerprint) <= 1024, "unknown device build")
    return {"fingerprint": fingerprint, "api": api}


def check_environment(adb):
    status = re.findall(r"(?im)^\s*thermal status:\s*([0-6])\b", adb("shell", "dumpsys", "thermalservice"))
    require(status == ["0"] and adb("shell", "settings", "get", "global", "low_power") == "0",
            "thermal state or Battery Saver active or unknown")


def times(output, token):
    require(output.splitlines().count("OK (1 test)") == 1
            and output.strip().endswith("INSTRUMENTATION_CODE: -1")
            and not re.search(r"FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_STATUS_CODE: -", output),
            "AndroidJUnitRunner did not complete exactly one successful test")
    rows = re.findall(r"^INSTRUMENTATION_STATUS: stream=NUVIO_JOURNEY (\S+) (\d+) (\d+)$",
                      output, re.MULTILINE)
    require(len(rows) == 1 and rows[0][0] == token, "missing or mismatched Home completion")
    return [int(x) for x in rows[0][1:]]


def installed_hash(adb, package):
    require(package in (APP, TEST), "unsafe package identity")
    location = adb("shell", "pm", "path", "--user", "0", package)
    require(re.fullmatch(r"package:/data/app/[A-Za-z0-9._/=+~-]+/base\.apk", location)
            and ".." not in location.removeprefix("package:").split("/"), "unexpected APK paths")
    return remote_sha(adb, location.removeprefix("package:"))


def installed(adb, package, sha):
    require(installed_hash(adb, package) == sha, "installed APK differs from planned APK")


def write(path, data):
    with path.open("x", encoding="utf-8") as output:
        json.dump(data, output, allow_nan=False, sort_keys=True, indent=2)
        output.write("\n")


def read(path):
    def invalid_constant(_):
        raise ValueError("nonfinite JSON value")

    def finite_float(value):
        result = float(value)
        require(math.isfinite(result), "nonfinite JSON value")
        return result

    return json.loads(read_evidence_bytes(path, MAX_RECORD_BYTES),
                      object_pairs_hook=validator["reject_duplicate_keys"],
                      parse_constant=invalid_constant, parse_float=finite_float)


def same_json(actual, expected):
    return json.dumps(actual, sort_keys=True, allow_nan=False) == json.dumps(expected, sort_keys=True, allow_nan=False)


def validate_plan(plan):
    require(isinstance(plan, dict) and set(plan) == {"id", "seed", "orders", "device", "sha256", "protocol"},
            "invalid capture plan shape")
    require(isinstance(plan["protocol"], dict) and type(plan["protocol"].get("version")) is int
            and plan["protocol"]["version"] == 2, "legacy capture lacks independent timing evidence")
    require(same_json(plan["protocol"], PROTOCOL), "protocol changed")
    require(isinstance(plan["id"], str) and re.fullmatch(r"[0-9a-f]{32}", plan["id"])
            and type(plan["seed"]) is int and 0 <= plan["seed"] < 2**64
            and isinstance(plan["orders"], list) and plan["orders"] == schedule(plan["seed"]),
            "invalid capture plan identity or order")
    device = plan["device"]
    require(isinstance(device, dict) and set(device) == {"fingerprint", "api"}
            and isinstance(device["fingerprint"], str) and 0 < len(device["fingerprint"]) <= 1024
            and type(device["api"]) is int and 34 <= device["api"] <= 1000, "invalid capture device")
    hashes = plan["sha256"]
    require(isinstance(hashes, dict) and set(hashes) == {"A", "B", "test"}
            and all(isinstance(value, str) and HEX_SHA.fullmatch(value) for value in hashes.values()),
            "invalid capture APK hashes")


def validate_receipt(receipt):
    require(isinstance(receipt, dict) and set(receipt) == {"arm", "app", "test", "times", "timingHash",
                                                           "reportHash", "traceHash"}
            and type(receipt["arm"]) is str and receipt["arm"] in ("A", "B")
            and all(isinstance(receipt[key], str) and HEX_SHA.fullmatch(receipt[key])
                    for key in ("app", "test", "timingHash", "reportHash", "traceHash"))
            and isinstance(receipt["times"], list) and len(receipt["times"]) == 2
            and all(type(value) is int for value in receipt["times"])
            and 0 < receipt["times"][0] < receipt["times"][1] <= (1 << 63) - 1,
            "invalid capture receipt")


def real_directory(path):
    require(path.is_dir() and not path.is_symlink(), "linked or missing capture directory")


def schedule(seed):
    rng = random.Random(seed)
    return [rng.choice(("AB", "BA")) for _ in range(LOOKS[-1])]


def remote_sha(adb, remote):
    line = adb("shell", "sha256sum", remote)
    parts = line.split(maxsplit=1)
    require("\n" not in line and len(parts) == 2 and HEX_SHA.fullmatch(parts[0])
            and parts[1] == remote, "invalid remote digest")
    return parts[0]


def remote_free_bytes(adb, directory):
    lines = adb("shell", "df", "-k", directory).splitlines()
    require(len(lines) == 2, "cannot establish device free space")
    fields = lines[1].split()
    require(len(fields) == 6 and fields[3].isascii() and fields[3].isdecimal()
            and len(fields[3]) <= 18 and re.fullmatch(r"[0-9]+%", fields[4]),
            "cannot establish device free space")
    return int(fields[3]) * 1024


def isolated_user_preflight(adb):
    # Package code is global across Android users even when install targets one user.
    # Refuse to replace an APK also installed in another user/profile.
    require(adb("shell", "am", "get-current-user") == "0", "benchmark requires the active owner user")
    lines = adb("shell", "pm", "list", "users").splitlines()
    require(lines and lines[0].strip() == "Users:" and 1 <= len(lines) - 1 <= 64,
            "cannot validate user isolation")
    ids = []
    for line in lines[1:]:
        match = re.fullmatch(r"\s*UserInfo\{([0-9]{1,9}):[^\n]*\}\s*(?:running)?\s*", line)
        require(match, "cannot validate user isolation")
        ids.append(match[1])
    require(ids.count("0") == 1 and len(ids) == len(set(ids)), "cannot validate user isolation")
    for user in ids:
        if user == "0":
            continue
        for package in (APP, TEST):
            packages = adb("shell", "pm", "list", "packages", "--user", user, package).splitlines()
            require(all(re.fullmatch(r"package:[A-Za-z0-9._]+", line) for line in packages)
                    and f"package:{package}" not in packages, "benchmark package present in another user")


def media_preflight(adb):
    # AndroidX may clear regular files in its package media root; no old evidence may
    # be present before any installation or instrumentation. Prior failed slots stay.
    adb("shell", "mkdir", "-p", MEDIA)
    require(not adb("shell", "find", MEDIA, "-mindepth", "1", "-maxdepth", "1", "-print"),
            "save previous benchmark media outside the test package before measuring")
    require(remote_free_bytes(adb, MEDIA) >= MAX_SLOT_BYTES + RESERVE_BYTES,
            "insufficient device media space")


def pull_outputs(adb, remote, root):
    # Only two expected regular files; never recursively pull unknown names/directories.
    entries = adb("shell", "find", remote, "-mindepth", "1", "-maxdepth", "1", "-print").splitlines()
    regular = adb("shell", "find", remote, "-mindepth", "1", "-maxdepth", "1", "-type", "f", "-print").splitlines()
    require(len(entries) == 2 and sorted(entries) == sorted(regular) and len(set(entries)) == 2,
            "unexpected benchmark output inventory")
    names = [entry.removeprefix(remote + "/") for entry in entries]
    require(all(entry.startswith(remote + "/") and SAFE_FILE.fullmatch(name)
                for entry, name in zip(entries, names)), "unsafe benchmark output filename")
    reports = [name for name in names if name.endswith("benchmarkData.json")]
    traces = [name for name in names if name.endswith((".perfetto-trace", ".trace"))]
    require(len(reports) == len(traces) == 1, "expected one report and one trace")
    require(shutil.disk_usage(root).free >= MAX_SLOT_BYTES + RESERVE_BYTES,
            "insufficient private capture space")
    verified = {}
    for name in reports + traces:
        source = remote + "/" + name
        limit = MAX_REPORT_BYTES if name in reports else MAX_TRACE_BYTES
        value = adb("shell", "stat", "-c", "%s", source)
        require(value.isascii() and value.isdecimal() and len(value) <= 10,
                "invalid benchmark output size")
        size = int(value)
        require(0 < size <= limit, "benchmark output exceeds size ceiling")
        expected = remote_sha(adb, source)
        dest = root / ("report.json" if name in reports else name)
        # Stream bytes with an enforced host limit, not a recursive/unbounded adb pull.
        adb("exec-out", "cat", source, output_file=dest, max_output=size)
        require(dest.stat().st_size == size and digest(dest) == expected
                and remote_sha(adb, source) == expected, "benchmark output changed during capture")
        verified["reportHash" if name in reports else "traceHash"] = expected
    return verified


def failed(root, phase):
    # Do not publish arbitrary device output. A failed slot/capture is never a result.
    # The private directory and remote staging/output remain for manual inspection.
    marker = root / "failure.json"
    if not marker.exists():
        write(marker, {"status": "invalid", "phase": phase,
                       "remoteMayStillRun": phase in ("instrumentation", "experiment")})


def record_failed_timing(root, token, output):
    # A failed command may still have emitted a valid token-qualified timing line.
    # Preserve only that bounded canonical fragment (never arbitrary stdout), and
    # never let it stand in for the successful timing record.
    if isinstance(output, bytes):
        try:
            output = output.decode("utf-8")
        except UnicodeDecodeError:
            return
    if not isinstance(output, str):
        return
    rows = re.findall(r"^INSTRUMENTATION_STATUS: stream=NUVIO_JOURNEY (\S+) (\d{1,19}) (\d{1,19})$",
                      output, re.MULTILINE)
    if len(rows) == 1 and rows[0][0] == token:
        try:
            record = make_timing_record(token, [int(x) for x in rows[0][1:]])
        except ValueError:
            return
        if not (root / "timing.txt").exists():
            with (root / "timing-failed.txt").open("xb") as target:
                target.write(record)


def measure(adb, stage, plan, arm, root, token):
    phase = "preflight"
    output = None
    remote = MEDIA + "/" + token
    require(arm in ("A", "B") and re.fullmatch(r"/data/local/tmp/nuvio-[0-9a-f]{32}", stage)
            and re.fullmatch(r"[0-9a-f]{32}-[0-9]{2}-[AB]", token)
            and token.startswith(plan["id"] + "-") and token.endswith("-" + arm),
            "unsafe capture slot identity")
    try:
        # Recheck before any replacement, not after altering package state.
        isolated_user_preflight(adb)
        media_preflight(adb)
        require(shutil.disk_usage(root).free >= MAX_SLOT_BYTES + RESERVE_BYTES,
                "insufficient private capture space")
        check_environment(adb)
        phase = "install"
        result = adb("shell", "pm", "install", "-r", "-t", "--user", "0", f"{stage}/{arm}.apk")
        require(result == "Success", "cannot replace isolated app, check version and signer")
        hashes = plan["sha256"]
        installed(adb, APP, hashes[arm])
        installed(adb, TEST, hashes["test"])
        check_environment(adb)
        adb("shell", "mkdir", remote)
        phase = "instrumentation"
        output = adb("shell", "am", "instrument", "--user", "0", "-w", "-r",
                     "-e", "androidx.benchmark.enabledRules", "macrobenchmark",
                     "-e", "androidx.benchmark.output.payload.turn", token,
                     "-e", "additionalTestOutputDir", remote, "-e", "class", CLASS, RUNNER)
        # Retain exact validated token/timestamps before any subsequent checks.
        timing = times(output, token)
        with (root / "timing.txt").open("xb") as record:
            record.write(make_timing_record(token, timing))
        parsed, timing_hash = read_timing_record(root / "timing.txt", token)
        require(parsed == timing, "timing record changed")
        phase = "post-instrumentation"
        check_environment(adb)
        installed(adb, APP, hashes[arm])
        installed(adb, TEST, hashes["test"])
        verified = pull_outputs(adb, remote, root)
        sample = observation(root, token, parsed)
        require(all(sample[key] == expected for key, expected in verified.items()),
                "observation differs from verified transfer")
        write(root / "receipt.json", dict(arm=arm, app=hashes[arm], test=hashes["test"],
              times=parsed, timingHash=timing_hash, reportHash=sample["reportHash"], traceHash=sample["traceHash"]))
        phase = "cleanup"
        # Only known new token directory, only after complete successful evidence, under
        # the same pinned device. Never erase failed/ongoing instrumentation outputs.
        adb("shell", "rm", "-rf", remote)
        return sample
    except (Exception, KeyboardInterrupt) as error:
        if phase == "instrumentation":
            record_failed_timing(root, token, error.output if isinstance(error, CommandFailure) else output)
        failed(root, phase)
        raise


def summarize(result, plan, turns):
    # The observations share one trace. These descriptive contrasts are
    # investigation pointers only and never add votes to the statistical gate.
    samples = {turn["slot"]: turn for turn in turns}
    for metric in result["metrics"].values():
        pair = metric["worstPair"]
        metric["traces"] = {}
        for arm in "AB":
            slot = f"{pair:02}-{arm}"
            metric["traces"][arm] = slot + "/" + samples[slot]["trace"]

    def diagnostic(slot):
        row = samples[slot]
        values = row["metrics"]
        return dict(afterFirstDrawMs=values["fullMs"] - values["initialMs"],
                    frameCount=row["frameCount"], jitMs=row["jitMs"], verificationMs=row["verificationMs"])

    deltas = []
    for i in range(1, result["pairs"] + 1):
        a, b = diagnostic(f"{i:02}-A"), diagnostic(f"{i:02}-B")
        deltas.append({key: b[key] - a[key] for key in a})
    result["diagnosticDeltas"] = {key: median(d[key] for d in deltas) for key in deltas[0]}
    result["calibration"] = plan["sha256"]["A"] == plan["sha256"]["B"]
    if result["calibration"] and result["status"] in ("improvement", "regression"):
        result["status"] = "calibration_failed"
    return dict(**result, turns=turns, sha256=plan["sha256"], session=plan["id"])


def experiment(out, plan, acquire):
    """Both acquisition and replay follow the first valid stopping point."""
    pairs, traces, turns = [], set(), []
    context = None
    for index, order in enumerate(plan["orders"], 1):
        block = {}
        for arm in order:
            label = f"{index:02}-{arm}"
            sample = acquire(out / label, plan["id"] + "-" + label, arm)
            build = sample["context"]["build"]
            require(build["fingerprint"] == plan["device"]["fingerprint"]
                    and build["version"]["sdk"] == plan["device"]["api"]
                    and (context is None or sample["context"] == context), "device or runtime changed")
            context = sample.pop("context")
            require(sample["traceHash"] not in traces, "reused trace")
            traces.add(sample["traceHash"])
            turns.append(dict(slot=label, **sample))
            block[arm] = sample["metrics"]
        pairs.append((order, block["A"], block["B"]))
        if index in LOOKS:
            result = decide(pairs)
            if result["status"] != "continue":
                return summarize(result, plan, turns)
    raise ValueError("no valid stopping point")


def capture(adb, files, hashes, out, seed=None, minimum_api=34):
    out.mkdir(mode=0o700, parents=True, exist_ok=False)
    phase = "preflight"
    try:
        check_environment(adb)
        physical = device(adb)
        require(type(minimum_api) is int and minimum_api >= 34 and physical["api"] >= minimum_api,
                "device API below prepared APK minimum")
        isolated_user_preflight(adb)
        media_preflight(adb)
        require(shutil.disk_usage(out).free >= MAX_SLOT_BYTES + RESERVE_BYTES,
                "insufficient private capture space")
        require(set(files) == set(hashes) == {"A", "B", "test"}
                and all(isinstance(value, str) and HEX_SHA.fullmatch(value) for value in hashes.values()), "invalid APK plan")
        require(installed_hash(adb, APP) in (hashes["A"], hashes["B"]),
                "prepare one exact isolated benchmark APK with compatible signed-in test data")
        apk_bytes = sum(path.stat().st_size for path in files.values())
        require(0 < apk_bytes and remote_free_bytes(adb, "/data/local/tmp") >= 2 * apk_bytes + RESERVE_BYTES,
                "insufficient device APK staging space")
        seed = secrets.randbits(64) if seed is None else seed
        require(type(seed) is int and 0 <= seed < 2**64, "invalid capture seed")
        plan = dict(id=secrets.token_hex(16), seed=seed, orders=schedule(seed), device=physical,
                    sha256=hashes, protocol=PROTOCOL)
        write(out / "plan.json", plan)
        stage = "/data/local/tmp/nuvio-" + plan["id"]
        phase = "staging"
        adb("shell", "mkdir", stage)
        for key, path in files.items():
            remote = f"{stage}/{key}.apk"
            adb("push", path, remote)
            require(remote_sha(adb, remote) == plan["sha256"][key], "staged APK differs from planned APK")
        # No install until all exact bytes, identity, media and space checks pass.
        isolated_user_preflight(adb)
        media_preflight(adb)
        check_environment(adb)
        phase = "test-install"
        require(adb("shell", "pm", "install", "-r", "-t", "--user", "0", stage + "/test.apk") == "Success",
                "cannot install test package")
        installed(adb, TEST, hashes["test"])
        start = time.monotonic()

        def acquire(root, token, arm):
            require(time.monotonic() - start <= MAX_SESSION_SECONDS, "capture exceeded session ceiling")
            root.mkdir(mode=0o700)
            print(f"Measuring {root.name}", file=sys.stderr, flush=True)
            return measure(adb, stage, plan, arm, root, token)

        phase = "experiment"
        result = experiment(out, plan, acquire)
        require(time.monotonic() - start <= MAX_SESSION_SECONDS, "capture exceeded session ceiling")
        phase = "cleanup"
        adb("shell", "rm", "-rf", stage)
        write(out / "elapsed.json", {"seconds": time.monotonic() - start})
        write(out / "result.json", result)
        return result
    except (Exception, KeyboardInterrupt):
        failed(out, phase)
        # Do not delete staged APKs or remote output on failure. A timed-out adb
        # client does not prove that the remote instrumentation has stopped.
        raise


def replay(out):
    real_directory(out)
    require(not (out / "failure.json").exists(), "invalid or interrupted capture")
    plan = read(out / "plan.json")
    validate_plan(plan)

    def acquire(root, token, arm):
        real_directory(root)
        require(not (root / "failure.json").exists(), "invalid or interrupted slot")
        receipt = read(root / "receipt.json")
        validate_receipt(receipt)
        timing, timing_hash = read_timing_record(root / "timing.txt", token)
        require(receipt["times"] == timing and receipt["timingHash"] == timing_hash, "changed timing evidence")
        sample = observation(root, token, timing)
        require(receipt["arm"] == arm and receipt["app"] == plan["sha256"][arm]
                and receipt["test"] == plan["sha256"]["test"]
                and all(sample[k] == receipt[k] for k in ("traceHash", "reportHash")),
                "changed evidence or crossed arms")
        return sample

    result = experiment(out, plan, acquire)
    require({d.name for d in out.iterdir() if d.is_dir()} == {t["slot"] for t in result["turns"]},
            "extra or missing experiment slots")
    require(same_json(result, read(out / "result.json")), "inconsistent decision record")
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_subparsers(dest="action", required=True)
    live = modes.add_parser("compare", help="use prepared Gradle trees and a signed-in benchmark app")
    live.add_argument("base", type=Path)
    live.add_argument("candidate", type=Path)
    live.add_argument("--device-serial", required=True, help="exact intended authorized adb serial (not retained)")
    live.add_argument("--ack-persistent-state", action="store_true", required=True,
                      help="confirm isolated signed-in test data are compatible and last tested APK remains installed")
    for mode in (live, modes.add_parser("replay")):
        mode.add_argument("output", type=Path)
    args = parser.parse_args()
    try:
        if args.action == "compare":
            files, hashes, minimum_api = apks(args.base, args.candidate)
            result = capture(phone(args.device_serial), files, hashes, args.output, minimum_api=minimum_api)
        else:
            result = replay(args.output)
    except (OSError, ValueError, TypeError, KeyError, IndexError, OverflowError, ET.ParseError,
            zipfile.BadZipFile) as error:
        print(f"Invalid experiment: {error}", file=sys.stderr)
        return 2
    print(json.dumps({key: value for key, value in result.items() if key != "turns"}, indent=2))
    return {"regression": 1, "inconclusive": 3, "calibration_failed": 2,
            "improvement": 0, "within_bounds": 0}[result["status"]]


if __name__ == "__main__":
    sys.exit(main())
