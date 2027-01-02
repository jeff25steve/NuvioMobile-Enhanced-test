#!/usr/bin/env python3
"""One-use public compiler research on the exact isolated branch; no raw output export."""
from __future__ import annotations

import argparse
import collections
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import signal
import stat
import subprocess
import sys
import tempfile
import threading
import time
import zipfile

REPO = "jeff25steve/NuvioMobile-Enhanced-test"
REF = "refs/heads/research/dot-plugin-contract-public-20270102"
PARENT = "5e4281a4d2ae066d763f3e5fc5c0be261d0d69a5"
SOURCE_TREE = "a95f4b252438d693b41518c46880cd12a849dd84"
RESEARCH_FILES = (
    ".github/workflows/plugin-contract-public-research.yml",
    "scripts/ci/plugin-contract-public-probe/graph.init.gradle",
    "scripts/ci/plugin-contract-public-probe/run.py",
    "scripts/ci/plugin-contract-public-probe/test_run.py",
)
MAX_LOG = 16 * 1024 * 1024
MAX_RECEIPT = 8192
SELECTOR = "com/nuvio/app/features/trailer/DistributionTrailerSelector.class"
PREFIX_TASK = "NUVIO_PLUGIN_PUBLIC_TASK="
PREFIX_CLASS = "NUVIO_PLUGIN_PUBLIC_CLASS="
PREFIX_MODULE = "NUVIO_PLUGIN_PUBLIC_MODULE="
PREFIX_GUARD = "NUVIO_PUBLIC_GUARD="
PREFIX_CAUSE = "NUVIO_PUBLIC_CAUSE_HASH="
PREFIX_CAUSE_CODE = "NUVIO_PUBLIC_CAUSE_CODE="
PREFIX_REJECT = "NUVIO_PUBLIC_REJECTED_HASH="
COMPILER_PREREQUISITES = {
    "kmpPartiallyResolvedDependenciesChecker", "checkKotlinCompilerVersion",
    "checkKotlinGradlePluginConfigurationErrors", "androidPreBuild",
    "preAndroidMainBuild", "generateAndroidMainEmptyResourceFiles",
    "packageAndroidMainResources", "parseAndroidMainLocalResources", "generateAndroidMainRFile",
    "compileAndroidMain",
}
ALLOWED_TASKS = {f":distribution-contracts:{task}" for task in COMPILER_PREREQUISITES} | {
    ":distribution-contracts:generateDistributionSelectorAbi",
}
REQUIRED_TASKS = {
    ":distribution-contracts:compileAndroidMain",
    ":distribution-contracts:generateDistributionSelectorAbi",
}
EXPECTED_CLASSES = {
    "contracts": {
        "com/nuvio/app/features/plugins/AddPluginRepositoryResult$Error.class": 1,
        "com/nuvio/app/features/plugins/AddPluginRepositoryResult$Success.class": 2,
        "com/nuvio/app/features/plugins/AddPluginRepositoryResult.class": 3,
        "com/nuvio/app/features/plugins/PluginManifest$$serializer.class": 4,
        "com/nuvio/app/features/plugins/PluginManifest$Companion.class": 5,
        "com/nuvio/app/features/plugins/PluginManifest.class": 6,
        "com/nuvio/app/features/plugins/PluginManifestScraper$$serializer.class": 7,
        "com/nuvio/app/features/plugins/PluginManifestScraper$Companion.class": 8,
        "com/nuvio/app/features/plugins/PluginManifestScraper.class": 9,
        "com/nuvio/app/features/plugins/PluginMediaTypeContractKt.class": 10,
        "com/nuvio/app/features/plugins/PluginRepositoryBackend$DefaultImpls.class": 11,
        "com/nuvio/app/features/plugins/PluginRepositoryBackend.class": 12,
        "com/nuvio/app/features/plugins/PluginRepositoryItem.class": 13,
        "com/nuvio/app/features/plugins/PluginRuntimeResult.class": 14,
        "com/nuvio/app/features/plugins/PluginScraper.class": 15,
        "com/nuvio/app/features/plugins/PluginSubtitleResult$$serializer.class": 16,
        "com/nuvio/app/features/plugins/PluginSubtitleResult$Companion.class": 17,
        "com/nuvio/app/features/plugins/PluginSubtitleResult.class": 18,
        "com/nuvio/app/features/plugins/PluginsUiState.class": 19,
        "com/nuvio/app/features/trailer/TrailerPlaybackBackend.class": 20,
        "com/nuvio/app/features/trailer/TrailerPlaybackSource.class": 21,
    },
}
EXPECTED_TRAILER_SELECTOR_SHA = "7f2b7dbc152d4fd6ef5123f3351e39f96b54b176a683f47dbefbf4f5c2bab10b"
FORBIDDEN_ENV = {
    "GITHUB_TOKEN", "GH_TOKEN", "ACTIONS_RUNTIME_TOKEN", "SENTRY_AUTH_TOKEN",
    "NUVIO_ANDROID_DISTRIBUTION", "NUVIO_IOS_DISTRIBUTION",
    "NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64", "RELEASE_PROPERTIES_BASE64",
    "RELEASE_KEYSTORE_BASE64", "TRAKT_CLIENT_SECRET", "SIMKL_CLIENT_SECRET",
    "GRADLE_ENCRYPTION_KEY", "DEVELOCITY_ACCESS_KEY", "GRADLE_ENTERPRISE_ACCESS_KEY",
    "CONTRIBUTIONS_URL", "DONATIONS_BASE_URL", "DONATIONS_DONATE_URL",
    "IMDB_RATINGS_API_BASE_URL", "IMDB_TAPFRAME_API_BASE_URL", "INTRODB_API_URL",
    "MDBLIST_CLIENT_ID", "NUVIO_SUPABASE_ANON_KEY", "NUVIO_SUPABASE_FALLBACK_URL",
    "NUVIO_SUPABASE_URL", "OMDB_API_KEY", "PREMIUMIZE_CLIENT_ID", "SENTRY_DSN",
    "SIMKL_APP_NAME", "SIMKL_CLIENT_ID", "SIMKL_REDIRECT_URI", "SUPPORTERS_WALL_URL",
    "TMDB_API_KEY", "TRAKT_CLIENT_ID", "TRAKT_REDIRECT_URI",
}
FORBIDDEN_PREFIXES = ("NUVIO_RELEASE_", "SENTRY_", "ORG_GRADLE_PROJECT_", "GRADLE_PROJECT_")

# Numeric public diagnostics, plus a bounded fixed-source position and symbol hash.
# 10 missing Compose runtime; 11 unresolved reference; 12 inaccessible class;
# 13 type/signature/syntax; 14 variant selection; 15 public dependency resolution;
# 16 SDK/toolchain; 17 Gradle DSL/task/API; 18 Kotlin compiler failure;
# 19 memory/daemon/timeout; 20 repository/network; 21 selector/public guard;
# 22 missing/duplicate/unexpected public outputs; 99 unclassified.
DIAGNOSTIC_PATTERNS = [
    (10, r"compose runtime.*(?:missing|not found|not on|could not)|incompatiblecomposeruntime|versionchecker|compose compiler requires|composecompiler.*runtime"),
    (11, r"unresolved reference|cannot resolve symbol"),
    (12, r"cannot access class|cannot access .* it is internal|class .* not found|noclassdeffounderror|classnotfoundexception"),
    (13, r"type mismatch|argument type mismatch|expecting |not enough information to infer|overrides nothing|no value passed for|incompatible types"),
    (14, r"no matching variant|ambiguous variants|cannot choose between|no variants exist"),
    (15, r"could not resolve all|could not resolve |could not find [a-z0-9_.-]+:|failed to transform"),
    (16, r"sdk location not found|failed to find target|android sdk.*(?:missing|not found)|unsupported class file major version|invalid source release|no java installation"),
    (17, r"task .* not found|task with name .* not found|project with path .* could not be found|script compilation error|could not get unknown property|no such method|nosuchmethoderror|could not find method|plugin .* was not found"),
    (18, r"compilationerror(?:exception)?|compilation error|kotlin compiler.*(?:failed|error)|backend internal error|frontendexception"),
    (19, r"outofmemoryerror|out of memory|daemon disappeared|daemon.*(?:crashed|terminated)|timed out|timeout"),
    (20, r"http (?:429|403|502|503|504)|connection refused|connection reset|unknownhostexception|could not get resource|read timed out|could not head"),
    (21, r"public plugin contract compiler graph rejected|nuvio_public_guard|compile-only distribution selector reached runtime"),
    (22, r"unexpected runtime abi class|runtime abi backend compilation failed|public class receipt|missing public tasks|unexpected public selector"),
]
DIAGNOSTIC_PATTERNS = [(code, re.compile(pattern, re.I)) for code, pattern in DIAGNOSTIC_PATTERNS]
SOURCE_IDS = {
    name: pos for pos, name in enumerate((
        "distribution-contracts/build.gradle.kts",
        "distribution-contracts/src/commonMain/kotlin/com/nuvio/app/features/trailer/TrailerPlaybackSource.kt",
        "distribution-contracts/src/commonMain/kotlin/com/nuvio/app/features/trailer/TrailerPlaybackBackend.kt",
        "distribution-contracts/src/commonMain/kotlin/com/nuvio/app/features/plugins/PluginModels.kt",
        "distribution-contracts/src/commonMain/kotlin/com/nuvio/app/features/plugins/PluginMediaTypeContract.kt",
        "distribution-contracts/src/commonMain/kotlin/com/nuvio/app/features/plugins/PluginRepositoryBackend.kt",
        "buildSrc/src/main/kotlin/com/nuvio/build/AppVersionAbi.kt",
        "buildSrc/src/main/kotlin/com/nuvio/build/RuntimeConfigAbi.kt",
        "buildSrc/src/main/kotlin/com/nuvio/build/DistributionPolicyAbi.kt",
        "buildSrc/src/main/kotlin/com/nuvio/build/DistributionSelectorAbi.kt",
        "buildSrc/settings.gradle.kts", "buildSrc/build.gradle.kts", "settings.gradle.kts", "build.gradle.kts",
    ), 1)
}


class Hold(Exception):
    def __init__(self, code: int):
        super().__init__(f"public qualification HOLD ({code})")
        self.code = code


def sha(value: bytes) -> str:
    return hashlib.sha256(value).hexdigest()


def git(*args: str, index_file: Path | None = None) -> str:
    # Source admission is not allowed to inherit alternate Git object/index/
    # worktree/config locations or credential helpers from the ambient process.
    env = {
        "PATH": "/usr/bin:/bin", "HOME": os.environ.get("RUNNER_TEMP", "/tmp"),
        "GIT_CONFIG_NOSYSTEM": "1", "GIT_CONFIG_GLOBAL": "/dev/null",
        "GIT_TERMINAL_PROMPT": "0", "LANG": "C.UTF-8", "LC_ALL": "C.UTF-8",
    }
    if index_file is not None:
        env["GIT_INDEX_FILE"] = str(index_file)
    return subprocess.check_output(["git", *args], env=env, stderr=subprocess.DEVNULL, text=True, timeout=30).strip()


def current_public_parent(runner: Path) -> str:
    # Explicit public read, no checkout credential helper, inherited Git config,
    # proxy or arbitrary executable path. The exact current ref is the lease.
    with tempfile.TemporaryDirectory(prefix="plugin-contract-public-parent-", dir=runner) as tmp:
        env = {
            "PATH": "/usr/bin:/bin", "HOME": tmp, "XDG_CONFIG_HOME": tmp,
            "GIT_CONFIG_NOSYSTEM": "1", "GIT_CONFIG_GLOBAL": "/dev/null",
            "GIT_TERMINAL_PROMPT": "0", "GIT_ASKPASS": "/bin/false",
            "LANG": "C.UTF-8", "LC_ALL": "C.UTF-8",
        }
        output = subprocess.check_output([
            "git", "-c", "credential.helper=", "ls-remote", "--exit-code",
            "https://github.com/" + REPO + ".git", "refs/heads/main-build-testing",
        ], cwd=tmp, env=env, stderr=subprocess.DEVNULL, text=True, timeout=30).strip()
    match = re.fullmatch(r"([a-f0-9]{40})[\t ]+refs/heads/main-build-testing", output)
    if not match:
        raise Hold(1)
    return match[1]


def positive_id(name: str) -> int:
    raw = os.environ.get(name, "")
    if not re.fullmatch(r"[1-9][0-9]{0,15}", raw):
        raise Hold(1)
    return int(raw)


def admit() -> tuple[Path, dict]:
    env = os.environ
    if (env.get("GITHUB_ACTIONS") != "true" or env.get("GITHUB_EVENT_NAME") != "push"
            or env.get("GITHUB_REPOSITORY") != REPO or env.get("GITHUB_REF") != REF
            or env.get("RUNNER_OS") != "Linux" or env.get("RUNNER_ARCH") != "X64"):
        raise Hold(1)
    if any(name in FORBIDDEN_ENV or name.startswith(FORBIDDEN_PREFIXES) for name in env):
        raise Hold(2)
    root = Path.cwd().resolve()
    if Path(env.get("GITHUB_WORKSPACE", "")).resolve() != root or Path(git("rev-parse", "--show-toplevel")).resolve() != root:
        raise Hold(1)
    parent_and_head = git("rev-list", "--parents", "-n", "1", "HEAD").split()
    if parent_and_head != [env.get("GITHUB_SHA"), PARENT] or not re.fullmatch(r"[a-f0-9]{40}", parent_and_head[0]):
        raise Hold(1)
    if (git("status", "--porcelain", "--untracked-files=all")
            or git("ls-files", "--others", "--ignored", "--exclude-standard")):
        raise Hold(1)
    if any(Path(name).exists() or Path(name).is_symlink() for name in ("local.properties", "distribution-contracts/build", "distribution-store/build")):
        raise Hold(2)
    if any(Path(name).is_symlink() for name in ("distribution-contracts", "distribution-store", "scripts/ci/plugin-contract-public-probe")):
        raise Hold(2)
    runner = Path(env.get("RUNNER_TEMP", "")).resolve(strict=True)
    if not runner.is_dir() or runner == root:
        raise Hold(1)
    if current_public_parent(runner) != PARENT:
        raise Hold(10)  # Current protected parent advanced; do not activate stale research.
    # Verify exact 120-path source overlay after removing exactly the four
    # research-only files from a temporary index, without modifying checkout.
    with tempfile.TemporaryDirectory(prefix="plugin-contract-source-index-", dir=runner) as tmp:
        index_file = Path(tmp) / "index"
        git("read-tree", "HEAD", index_file=index_file)
        git("update-index", "--force-remove", "--", *RESEARCH_FILES, index_file=index_file)
        if git("write-tree", index_file=index_file) != SOURCE_TREE:
            raise Hold(1)
    receipt = {
        "schema": 1, "sourceTree": SOURCE_TREE, "testedTree": git("rev-parse", "HEAD^{tree}"),
        "testedCommit": parent_and_head[0], "runId": positive_id("GITHUB_RUN_ID"),
        "attempt": positive_id("GITHUB_RUN_ATTEMPT"), "liveParent": PARENT,
        "stage": 0, "status": 0,
    }
    return runner, receipt


def write_receipt(runner: Path, receipt: dict) -> None:
    data = (json.dumps(receipt, sort_keys=True, separators=(",", ":")) + "\n").encode()
    if not (0 < len(data) <= MAX_RECEIPT):
        raise Hold(9)
    target = runner / "plugin-contract-public-receipt.json"
    if target.is_symlink() or (target.exists() and not target.is_file()):
        raise Hold(9)
    with tempfile.NamedTemporaryFile(dir=runner, prefix="plugin-contract-receipt-", delete=False) as temp:
        temp.write(data)
        pending = Path(temp.name)
    try:
        os.replace(pending, target)
    finally:
        pending.unlink(missing_ok=True)


def bounded_command(args: list[str], env: dict, log: Path, timeout_sec: int) -> tuple[int, int, bool]:
    """Drain and bound local logs, including a failed daemon; never print them."""
    start = time.monotonic()
    size = 0
    truncated = False
    process = subprocess.Popen(args, env=env, stdout=subprocess.PIPE,
                               stderr=subprocess.STDOUT, start_new_session=True)
    assert process.stdout is not None

    def drain() -> None:
        nonlocal size, truncated
        with log.open("xb") as target:
            for chunk in iter(lambda: process.stdout.read(65536), b""):
                allowed = min(len(chunk), MAX_LOG - size)
                if allowed:
                    target.write(chunk[:allowed])
                    size += allowed
                if allowed != len(chunk):
                    truncated = True

    reader = threading.Thread(target=drain, daemon=True)
    reader.start()
    try:
        code = process.wait(timeout=timeout_sec)
    except subprocess.TimeoutExpired:
        try:
            os.killpg(process.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass
        process.wait(timeout=15)
        code = 124
    except BaseException:
        try:
            os.killpg(process.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass
        process.wait(timeout=15)
        raise
    finally:
        reader.join(timeout=15)
        if reader.is_alive():
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            reader.join(timeout=5)
            truncated = True
    return code, int((time.monotonic() - start) * 1000), truncated


def read_log(log: Path) -> list[str]:
    if log.is_symlink() or not log.is_file() or log.stat().st_size > MAX_LOG:
        raise Hold(9)
    return log.read_text(encoding="utf-8", errors="replace").splitlines()


def read_graph(log: Path) -> tuple[set[str], dict[str, dict[str, str]]]:
    tasks: set[str] = set()
    classes: dict[str, dict[str, str]] = {role: {} for role in EXPECTED_CLASSES}
    for line in read_log(log):
        if line.startswith(PREFIX_TASK):
            task = line.removeprefix(PREFIX_TASK)
            if task not in ALLOWED_TASKS or task in tasks:
                raise Hold(5)
            tasks.add(task)
        elif line.startswith(PREFIX_CLASS):
            fields = line.removeprefix(PREFIX_CLASS).split(" ")
            if len(fields) != 3:
                raise Hold(7)
            role, name, digest = fields
            if (role not in EXPECTED_CLASSES or name not in EXPECTED_CLASSES[role]
                    or name in classes[role] or not re.fullmatch(r"[a-f0-9]{64}", digest)):
                raise Hold(7)
            classes[role][name] = digest
    if not REQUIRED_TASKS <= tasks:
        raise Hold(5)
    return tasks, classes


def read_module_hashes(log: Path) -> list[str]:
    digests = [line.removeprefix(PREFIX_MODULE) for line in read_log(log) if line.startswith(PREFIX_MODULE)]
    if len(digests) > 1 or any(not re.fullmatch(r"[a-f0-9]{64}", digest) for digest in digests):
        raise Hold(7)
    return digests


def graph_hash(tasks: set[str]) -> str:
    return sha("\n".join(sorted(tasks)).encode())


def diagnostic_receipt(log: Path, failed: bool) -> dict:
    counts: collections.Counter[int] = collections.Counter()
    causes: set[str] = set()
    rejected: set[str] = set()
    guards: set[int] = set()
    positions: list[list[int | str]] = []
    position_seen: set[tuple] = set()
    for raw in read_log(log):
        if raw.startswith(PREFIX_GUARD) and raw.removeprefix(PREFIX_GUARD) in ("1", "2", "3", "4", "5"):
            guards.add(int(raw.removeprefix(PREFIX_GUARD)))
        if raw.startswith(PREFIX_CAUSE):
            digest = raw.removeprefix(PREFIX_CAUSE)
            if re.fullmatch(r"[a-f0-9]{64}", digest) and len(causes) < 20:
                causes.add(digest)
        if raw.startswith(PREFIX_REJECT):
            digest = raw.removeprefix(PREFIX_REJECT)
            if re.fullmatch(r"[a-f0-9]{64}", digest) and len(rejected) < 10:
                rejected.add(digest)
        if raw.startswith(PREFIX_CAUSE_CODE):
            code = raw.removeprefix(PREFIX_CAUSE_CODE)
            if code in {str(n) for n in range(10, 23)}:
                counts[int(code)] += 1
        # Limit each diagnostic line and never export raw content.
        line = raw[:4096]
        codes = [code for code, pattern in DIAGNOSTIC_PATTERNS if pattern.search(line)]
        counts.update(codes)
        if line.startswith(("e: ", "error: ", "w: ")) and len(positions) < 24:
            for path, source_id in sorted(SOURCE_IDS.items(), key=lambda row: -len(row[0])):
                match = re.search(re.escape(path) + r":([0-9]{1,6}):([0-9]{1,6})", line)
                if not match:
                    continue
                symbol = re.search(r"(?:[Uu]nresolved reference|[Cc]annot access class) ['\x22]([A-Za-z_$][A-Za-z0-9_.$]{0,95})['\x22]", line)
                category = codes[0] if codes else 99
                pos = (source_id, int(match[1]), int(match[2]), category, sha(symbol[1].encode()) if symbol else "")
                if pos not in position_seen:
                    position_seen.add(pos)
                    positions.append(list(pos))
                    # Only fixed source ID, coordinates, category and symbol hash.
                    print("PUBLIC_DIAGNOSTIC", *pos)
                break
    if failed and not counts:
        counts[99] += 1
    # Both ordinary public logs and the artifact carry hashes, not identifiers.
    for cause in sorted(causes):
        print("PUBLIC_CAUSE_HASH", cause)
    for digest in sorted(rejected):
        print("PUBLIC_REJECTED_HASH", digest)
    return {
        "codes": [[code, min(count, 1000000)] for code, count in sorted(counts.items())],
        "guardCodes": sorted(guards),
        "causeHashes": sorted(causes), "rejectedHashes": sorted(rejected),
        "positions": positions,
    }


def verify_selector(selector: Path) -> str:
    if selector.is_symlink() or not selector.is_file() or selector.stat().st_size > 65536 + 4096:
        raise Hold(7)
    with zipfile.ZipFile(selector) as jar:
        if jar.namelist() != [SELECTOR]:
            raise Hold(7)
        entry = jar.getinfo(SELECTOR)
        mode = stat.S_IFMT(entry.external_attr >> 16)
        if (entry.is_dir() or entry.flag_bits & 1 or mode not in (0, stat.S_IFREG)
                or entry.compress_type != zipfile.ZIP_STORED
                or entry.compress_size != entry.file_size or not 8 <= entry.file_size <= 65536):
            raise Hold(7)
        content = jar.read(SELECTOR)
        if content[:4] != b"\xca\xfe\xba\xbe" or int.from_bytes(content[6:8], "big") != 55:
            raise Hold(7)
    return sha(selector.read_bytes())


def sterile_environment(runner: Path) -> tuple[dict[str, str], Path]:
    # Only official, pre-installed tool paths from verified setup steps cross
    # the environment boundary. Java options, proxy, HOME and Gradle inputs
    # are not inherited. Keep every generated compiler/cache directory local.
    java_home = Path(os.environ.get("JAVA_HOME", "")).resolve(strict=True)
    sdk_home = Path(os.environ.get("ANDROID_HOME", "")).resolve(strict=True)
    sdk_root = os.environ.get("ANDROID_SDK_ROOT")
    if (not (java_home / "bin/java").is_file() or not (java_home / "bin/javap").is_file()
            or not (sdk_home / "platforms/android-37.1/android.jar").is_file()
            or not (sdk_home / "build-tools/36.0.0/aapt2").is_file()
            or (sdk_root and Path(sdk_root).resolve(strict=True) != sdk_home)):
        raise Hold(3)
    locations = {
        "HOME": runner / "plugin-contract-public-user-home",
        "GRADLE_USER_HOME": runner / "plugin-contract-public-gradle-home",
        "ANDROID_USER_HOME": runner / "plugin-contract-public-android-home",
        "TMPDIR": runner / "plugin-contract-public-tmp",
        "NUVIO_PUBLIC_PROJECT_CACHE_DIR": runner / "plugin-contract-public-project-cache",
        "XDG_CONFIG_HOME": runner / "plugin-contract-public-xdg-config",
        "XDG_CACHE_HOME": runner / "plugin-contract-public-xdg-cache",
    }
    logs = runner / "plugin-contract-public-local-logs"
    if any(path.exists() or path.is_symlink() for path in (*locations.values(), logs)):
        raise Hold(2)
    if any(not re.fullmatch(r"/[A-Za-z0-9_./+-]+", str(path))
           for path in (*locations.values(), java_home, sdk_home, logs)):
        raise Hold(2)
    for path in (*locations.values(), logs):
        path.mkdir(mode=0o700)
    gradle_home = locations["GRADLE_USER_HOME"]
    (gradle_home / "init.d").mkdir()
    shutil.copyfile(".github/gradle/maven-central-mirror.init.gradle", gradle_home / "init.d/maven-central-mirror.init.gradle")
    env = {key: str(path) for key, path in locations.items()}
    env.update({
        "JAVA_HOME": str(java_home), "ANDROID_HOME": str(sdk_home),
        "ANDROID_SDK_ROOT": str(sdk_home), "GITHUB_ACTIONS": "true", "CI": "true",
        "PATH": str(java_home / "bin") + ":/usr/bin:/bin",
        "LANG": "C.UTF-8", "LC_ALL": "C.UTF-8", "TZ": "UTC",
        "JAVA_TOOL_OPTIONS": f"-Duser.home={locations['HOME']} -Djava.io.tmpdir={locations['TMPDIR']}",
        "JDK_JAVA_OPTIONS": "", "_JAVA_OPTIONS": "", "PYTHONDONTWRITEBYTECODE": "1",
        "GIT_CONFIG_NOSYSTEM": "1", "GIT_CONFIG_GLOBAL": "/dev/null",
        "GIT_TERMINAL_PROMPT": "0",
    })
    return env, logs


def verify_dry_output_absent() -> None:
    root = Path("distribution-contracts/build")
    if root.is_symlink():
        raise Hold(7)
    if not root.exists():
        return
    if not root.is_dir() or root.absolute() != root.resolve():
        raise Hold(7)
    def walk_failure(error):
        raise error
    count = 0
    for folder, dirs, files in os.walk(root, followlinks=False, onerror=walk_failure):
        for name in (*dirs, *files):
            count += 1
            path = Path(folder) / name
            kind = path.lstat().st_mode
            if (count > 2048 or len(path.relative_to(root).parts) > 24
                    or stat.S_ISLNK(kind) or not (stat.S_ISDIR(kind) or stat.S_ISREG(kind))
                    or name.endswith(".class") or name == "selector.jar"):
                raise Hold(7)


def run_probe(runner: Path, receipt: dict) -> None:
    env, logs = sterile_environment(runner)
    args = [
        "./gradlew", ":distribution-contracts:compileAndroidMain",
        ":distribution-contracts:generateDistributionSelectorAbi",
        "-Pnuvio.runtimeConfig.phase=producer", "-Pnuvio.android.distribution=playstore",
        "-Pnuvio.ios.distribution=appstore", "--configure-on-demand", "--no-configuration-cache",
        "--no-build-cache", "--no-daemon", "--no-scan", "--max-workers=2", "--console=plain",
        "--project-cache-dir", env["NUVIO_PUBLIC_PROJECT_CACHE_DIR"],
        "-Dorg.gradle.vfs.watch=false", "-Dorg.gradle.jvmargs=-Xmx3g -Xms256m -Dfile.encoding=UTF-8",
        "-Pkotlin.daemon.jvmargs=-Xmx2g -Xms256m",
        "--init-script", str(Path(__file__).with_name("graph.init.gradle").resolve()),
    ]
    # Positive public dependency setup: the fresh wrapper/Gradle home downloads only
    # from checked-in public repositories; never assume a cold runner has offline caches.
    receipt["stage"] = 1
    version_log = logs / "version.log"
    code, duration, truncated = bounded_command(["./gradlew", "--version"], env, version_log, 180)
    receipt["toolchainMs"] = duration
    receipt["toolchainExit"] = code
    version = "\n".join(read_log(version_log))
    if (code or truncated or "Gradle 9.9.4" not in version
            or not re.search(r"^Launcher JVM:\s+27(?:[.\s]|$)", version, re.M)):
        receipt["diagnostics"] = diagnostic_receipt(version_log, True)
        raise Hold(3)
    dry = logs / "dry.log"
    receipt["stage"] = 2
    code, duration, truncated = bounded_command(args + ["--dry-run"], env, dry, 360)
    receipt["dryMs"], receipt["dryExit"], receipt["dryTruncated"] = duration, code, int(truncated)
    receipt["diagnostics"] = diagnostic_receipt(dry, bool(code or truncated))
    if code or truncated:
        raise Hold(4)
    dry_tasks, dry_classes = read_graph(dry)
    if any(dry_classes.values()) or read_module_hashes(dry):
        raise Hold(5)
    receipt["dryTaskCount"], receipt["dryGraphHash"] = len(dry_tasks), graph_hash(dry_tasks)
    verify_dry_output_absent()
    print("PUBLIC_GRAPH_ADMITTED", len(dry_tasks))
    live = logs / "live.log"
    receipt["stage"] = 3
    code, duration, truncated = bounded_command(args, env, live, 600)
    receipt["liveMs"], receipt["liveExit"], receipt["liveTruncated"] = duration, code, int(truncated)
    receipt["diagnostics"] = diagnostic_receipt(live, bool(code or truncated))
    if code or truncated:
        raise Hold(6)
    live_tasks, classes = read_graph(live)
    if dry_tasks != live_tasks:
        raise Hold(5)
    receipt["liveTaskCount"], receipt["liveGraphHash"] = len(live_tasks), graph_hash(live_tasks)
    for role, expected in EXPECTED_CLASSES.items():
        if set(classes[role]) != set(expected):
            raise Hold(7)
    receipt["classes"] = sorted([
        [EXPECTED_CLASSES[role][name], digest]
        for role, entries in classes.items() for name, digest in entries.items()
    ])
    module_hashes = read_module_hashes(live)
    if len(module_hashes) != 1:
        raise Hold(7)
    receipt["kotlinModuleSha256"] = module_hashes[0]
    selector = Path("distribution-contracts/build/generated/distribution-selector-abi/selector.jar")
    receipt["selectorSha256"] = verify_selector(selector)
    if receipt["selectorSha256"] != EXPECTED_TRAILER_SELECTOR_SHA:
        raise Hold(7)
    api = subprocess.check_output(["javap", "-s", "-p", "-classpath", str(selector),
                                   "com.nuvio.app.features.trailer.DistributionTrailerSelector"],
                                  env=env, stderr=subprocess.DEVNULL, text=True, timeout=30)
    if ("  public static com.nuvio.app.features.trailer.TrailerPlaybackBackend backend();" not in api.splitlines()
            or "    descriptor: ()Lcom/nuvio/app/features/trailer/TrailerPlaybackBackend;" not in api.splitlines()):
        raise Hold(7)
    receipt["stage"], receipt["status"] = 4, 1
    print("PUBLIC_PLUGIN_CONTRACT_COMPILE_CLEAR", len(live_tasks), len(receipt["classes"]))


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--admit", action="store_true")
    parser.add_argument("--run", action="store_true")
    args = parser.parse_args()
    if args.admit == args.run:
        return 2
    try:
        runner, receipt = admit()
    except Hold as exc:
        print("PUBLIC_ADMISSION_HOLD", exc.code)
        return 1
    except (OSError, subprocess.SubprocessError, ValueError):
        print("PUBLIC_ADMISSION_HOLD", 8)
        return 1
    write_receipt(runner, receipt)
    if args.admit:
        print("PUBLIC_SOURCE_ADMITTED")
        return 0
    error = 0
    def interrupt(_signum, _frame):
        raise InterruptedError("public research cancelled")
    signal.signal(signal.SIGTERM, interrupt)
    signal.signal(signal.SIGINT, interrupt)
    try:
        run_probe(runner, receipt)
    except Hold as exc:
        error = exc.code
    except (OSError, ValueError, subprocess.SubprocessError, zipfile.BadZipFile):
        error = 8
    finally:
        if error:
            receipt["status"] = -1
            receipt["holdCode"] = error
            if error in (5, 7) and not receipt.get("diagnostics", {}).get("codes"):
                receipt.setdefault("diagnostics", {})["codes"] = [[21 if error == 5 else 22, 1]]
        write_receipt(runner, receipt)
    if error:
        print("PUBLIC_QUALIFICATION_HOLD", error, "stage", receipt["stage"])
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
