"""Checked AndroidX evidence for the paired cold Home journey."""
import hashlib
import os
import stat
from pathlib import Path
import re
import runpy

ROOT = Path(__file__).resolve().parents[2]
validator = runpy.run_path(str(ROOT / "scripts/validate-android-macrobenchmark-json.py"))
TEST = "com.nuvio.android.baselineprofile"
CLASS = TEST + ".PairedHomeBenchmark"
CASE = "coldHomeAndScroll"


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def digest(path, limit=None):
    """Stream a single stable regular file, bounded to its original length."""
    path = Path(path)
    try:
        before_path = path.lstat()
        require(stat.S_ISREG(before_path.st_mode) and before_path.st_size > 0
                and (limit is None or before_path.st_size <= limit),
                "missing, linked, nonregular, empty or oversized evidence")
        flags = (os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0) |
                 getattr(os, "O_NONBLOCK", 0) | getattr(os, "O_BINARY", 0))
        with open(path, "rb", opener=lambda name, _flags: os.open(name, flags)) as stream:
            before = os.fstat(stream.fileno())
            require(stat.S_ISREG(before.st_mode) and os.path.samestat(before_path, before)
                    and before.st_size == before_path.st_size
                    and before.st_mtime_ns == before_path.st_mtime_ns
                    and before.st_ctime_ns == before_path.st_ctime_ns
                    and (limit is None or before.st_size <= limit), "evidence changed before hash")
            checksum = hashlib.sha256()
            remaining = before.st_size
            while remaining:
                chunk = stream.read(min(remaining, 1024 * 1024))
                require(chunk, "evidence shortened during hash")
                checksum.update(chunk)
                remaining -= len(chunk)
            require(not stream.read(1), "evidence grew during hash")
            after = os.fstat(stream.fileno())
            after_path = path.lstat()
            require(os.path.samestat(before, after_path)
                    and before.st_size == after.st_size == after_path.st_size
                    and before.st_mtime_ns == after.st_mtime_ns == after_path.st_mtime_ns
                    and before.st_ctime_ns == after.st_ctime_ns == after_path.st_ctime_ns,
                    "evidence changed during hash")
            return checksum.hexdigest()
    except OSError:
        raise ValueError("cannot hash evidence snapshot") from None


# Only the compact paired report is read into an immutable snapshot. APK and
# Perfetto hashing remain streaming; device traces can be substantially larger.
REPORT_LIMIT = 16 * 1024 * 1024
TRACE_LIMIT = 240 * 1024 * 1024
TIMING_LIMIT = 512
TURN_TOKEN = re.compile(r"[A-Za-z0-9._-]{1,128}")
TIMING_RECORD = re.compile(rb"NUVIO_JOURNEY ([A-Za-z0-9._-]{1,128}) ([1-9][0-9]{0,18}) ([1-9][0-9]{0,18})\n")
MAX_JOURNEY_MS = (1 << 63) - 1


def read_evidence_bytes(path, limit):
    """Bounded immutable snapshot of one regular evidence file, no leaf links."""
    path = Path(path)
    try:
        before_path = path.lstat()
        require(stat.S_ISREG(before_path.st_mode) and 0 < before_path.st_size <= limit,
                "missing, linked, nonregular, empty or oversized evidence")
        flags = (os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0) |
                 getattr(os, "O_NONBLOCK", 0) | getattr(os, "O_BINARY", 0))
        with open(path, "rb", opener=lambda name, _flags: os.open(name, flags)) as stream:
            before = os.fstat(stream.fileno())
            require(stat.S_ISREG(before.st_mode) and os.path.samestat(before_path, before)
                    and 0 < before.st_size <= limit, "evidence changed before read")
            raw = stream.read(before.st_size + 1)
            after = os.fstat(stream.fileno())
            require(len(raw) == before.st_size == after.st_size
                    and before.st_mtime_ns == after.st_mtime_ns
                    and before.st_ctime_ns == after.st_ctime_ns, "evidence changed during read")
            return raw
    except OSError:
        raise ValueError("cannot read evidence snapshot") from None


def make_timing_record(token, times):
    """Minimal token-qualified status: never retain arbitrary instrumentation output."""
    require(isinstance(token, str) and TURN_TOKEN.fullmatch(token),
            "invalid journey token")
    require(isinstance(times, (list, tuple)) and len(times) == 2
            and all(type(t) is int for t in times)
            and 0 < times[0] < times[1] <= MAX_JOURNEY_MS, "invalid journey timestamps")
    return f"NUVIO_JOURNEY {token} {times[0]} {times[1]}\n".encode("ascii")


def read_timing_record(path, token):
    """Parse and hash the same bounded canonical status bytes for format-2 replay."""
    raw = read_evidence_bytes(path, TIMING_LIMIT)
    match = TIMING_RECORD.fullmatch(raw)
    require(match is not None, "malformed journey timing record")
    times = [int(match[2]), int(match[3])]
    require(raw == make_timing_record(token, times), "foreign or invalid journey timing record")
    return times, hashlib.sha256(raw).hexdigest()


def observation(root, token, times):
    """Derive every endpoint from one launch. Frames are never experimental units."""
    path = root / "report.json"
    raw = read_evidence_bytes(path, REPORT_LIMIT)
    data = validator["read_report_bytes"](raw, {CASE})
    context = data["context"].copy()
    require(context.pop("payload", None) == {"turn": token}, "stale or foreign report")
    require(len(data["benchmarks"]) == 1, "ambiguous result")
    result = data["benchmarks"][0]
    require(result["className"] == CLASS and result.get("repeatIterations") == 1
            and result.get("thermalThrottleSleepSeconds") == 0
            and result.get("warmupIterations") == 0, "unexpected test or compilation cohort")
    outputs = result.get("profilerOutputs")
    require(outputs and len(outputs) == 1 and outputs[0]["type"] == "PerfettoTrace"
            and outputs[0]["label"] == "Trace Iteration 0", "expected exactly one iteration trace")
    trace = outputs[0]["filename"]
    require(re.fullmatch(r"[a-zA-Z0-9._-]+[.](?:perfetto-trace|trace)", trace), "invalid trace")
    require(len(times) == 2 and all(type(t) is int for t in times)
            and 0 < times[0] < times[1] <= result["totalRunTimeNs"] / 1e6,
            "invalid journey timestamps")
    ready, end = times

    def single(key):
        require(key in result["metrics"], f"missing {key}")
        return result["metrics"][key]["runs"][0]

    def frames(key):
        sampled = result.get("sampledMetrics", {})
        require(key in sampled, f"missing {key}")
        values = sorted(sampled[key]["runs"][0])
        require(len(values) == single("frameCount") and len(values) >= 2, "frame count mismatch")
        for p in (50, 90, 95, 99):
            validator["matches_summary"](key, f"P{p}", sampled[key][f"P{p}"],
                                         validator["percentile"](values, p))
        return values

    cpu = frames("frameDurationCpuMs")
    overrun = frames("frameOverrunMs")
    metrics = dict(
        initialMs=single("timeToInitialDisplayMs"), fullMs=single("timeToFullDisplayMs"),
        readyMs=ready, scrollMs=end - ready, journeyMs=end,
        maxOverrunMs=max(overrun), frameCpuMs=sum(cpu), missedFrames=sum(v > 0 for v in overrun),
        rssAnonKb=single("memoryRssAnonMaxKb"), rssFileKb=single("memoryRssFileMaxKb"),
        artMs=single("artJitSumMs") + single("artVerifyClassSumMs"),
    )
    require(cpu[0] >= 0 and metrics["rssAnonKb"] > 0 and metrics["rssFileKb"] > 0
            and metrics["initialMs"] <= metrics["fullMs"] <= end, "inconsistent measurements")
    return dict(metrics=metrics, context=context, trace=trace, traceHash=digest(root / trace, TRACE_LIMIT),
                reportHash=hashlib.sha256(raw).hexdigest(), frameCount=len(cpu),
                jitMs=single("artJitSumMs"), verificationMs=single("artVerifyClassSumMs"))
