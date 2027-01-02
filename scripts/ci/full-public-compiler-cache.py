#!/usr/bin/env python3
"""Exact research-branch Full compiler experiment; never runs a package or private phase."""
import argparse
import hashlib
import json
import os
import pathlib
import re
import shutil
import signal
import stat
import subprocess
import time
import zipfile
from stock_invalidation import MARKER, LIMIT, MAX_LINE, diagnose

P = pathlib.Path
REPO = "jeff25steve/NuvioMobile-Enhanced-test"
REF = "refs/heads/research/full-public-stock-cache-20270102"
TASK = ":composeApp:compileAndroidMain"
UI = "95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab"
UI_BLOB = "6ca522abe745785ef62b6a06793ff1af87399c35"
GAV = P("androidx/media3/media3-exoplayer/1.11.1")
EXO = {
    "media3-exoplayer-1.11.1.aar": "da399ad3d6fc3ea51f456aba9537807e27732c6ab69778e81d065ad52176b7c5",
    "media3-exoplayer-1.11.1.pom": "f540fd426f3ed2cf58792fad094052876817d764f88b2a072e530105dfe9d797",
    "media3-exoplayer-1.11.1.module": "9663cff9afce1d32a45ec3733c3bf2090252fff6f3a45a32bc26e9190a59c517",
    "media3-exoplayer-1.11.1-sources.jar": "201d1c5a9ad4956eb087a63b2bf52202b99205fc36c626220948affbc3f1d162",
}
FLAGS = [
    "--no-daemon", "--no-configuration-cache", "--build-cache",
    "--max-workers=2", "--console=plain", "--stacktrace", "--profile", "--info",
    "-Dorg.gradle.vfs.watch=false",
    "-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
    "-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC",
    "-Pnuvio.runtimeConfig.phase=producer", "-Pnuvio.android.distribution=full",
    "-Pnuvio.ios.distribution=appstore",
]
KEY = re.compile(r"^Build cache key for task ':composeApp:compileAndroidMain' is ([0-9a-f]{32})$")
MAX_LOG = 64 * 1024**2
MAX_DOC = 16 * 1024**2


def check(ok, msg):
    if not ok:
        raise ValueError(msg)


def sha(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def canonical(path, exists=True):
    path = P(path).absolute()
    check(path == path.resolve(strict=exists), "Noncanonical or linked path")
    return path


def regular(path, cap, allow_empty=False):
    path = canonical(path)
    st = path.lstat()
    check(stat.S_ISREG(st.st_mode) and st.st_nlink == 1 and
          (0 if allow_empty else 1) <= st.st_size <= cap, "Invalid regular input")
    return path


def unique(pairs):
    result = {}
    for key, value in pairs:
        check(key not in result, "Duplicate document key")
        result[key] = value
    return result


def load(raw):
    def invalid(_):
        raise ValueError("Nonfinite document")
    return json.loads(raw, object_pairs_hook=unique, parse_constant=invalid)


def encoded(value):
    return (json.dumps(value, sort_keys=True, separators=(",", ":"), allow_nan=False) + "\n").encode()


def write(path, value):
    data = encoded(value)
    check(len(data) <= MAX_DOC, "Document bound")
    with path.open("xb") as stream:
        stream.write(data)
    return hashlib.sha256(data).hexdigest()


def git(root, *args):
    return subprocess.check_output(["git", "-C", str(root), *args], text=True).strip()


def context(tree):
    root = canonical(P.cwd())
    check(os.environ.get("GITHUB_REPOSITORY") == REPO and os.environ.get("GITHUB_REF") == REF
          and os.environ.get("GITHUB_EVENT_NAME") == "push", "Exact isolated research push only")
    event = os.environ.get("GITHUB_SHA", "")
    run, attempt = os.environ.get("GITHUB_RUN_ID", ""), os.environ.get("GITHUB_RUN_ATTEMPT", "")
    check(re.fullmatch(r"[0-9a-f]{40}", event) and re.fullmatch(r"[0-9a-f]{40}", tree)
          and re.fullmatch(r"[1-9][0-9]{0,20}", run) and re.fullmatch(r"[1-9][0-9]{0,5}", attempt),
          "Invalid event identity")
    check(git(root, "rev-parse", "HEAD") == event and git(root, "rev-parse", "HEAD^{tree}") == tree,
          "Source event/tree mismatch")
    check(not git(root, "status", "--porcelain"), "Source checkout changed")
    check(not os.path.lexists(root / "local.properties"), "Runtime properties must be absent")
    check((root / "buildSrc/src/main/kotlin/com/nuvio/build/RuntimeConfigAbi.kt").is_file(),
          "Full stable runtime ABI prerequisite missing")
    return root, dict(schema=1, event=event, tree=tree, run=run, attempt=attempt, task=TASK,
                      phase="producer", distribution="full", ios="appstore", flags=FLAGS)


def scratch_path(path, exists=True):
    path = canonical(path, exists=exists)
    temp = canonical(os.environ["RUNNER_TEMP"])
    check(path == temp / "nuvio-full-public-compiler", "Unexpected experiment scratch")
    return path


def output(key, value):
    check(re.fullmatch(r"[a-z_]+", key) and re.fullmatch(r"[A-Za-z0-9]+", str(value)), "Invalid output")
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as stream:
        stream.write(f"{key}={value}\n")


def media_paths(transport):
    return {"media/ui.aar": UI, **{f"media/exo/{GAV.as_posix()}/{name}": digest for name, digest in EXO.items()}}


def verify_media(root, transport):
    for rel, expected in media_paths(transport).items():
        file = regular(transport / rel, 32 * 1024**2)
        check(sha(file) == expected, "Public Media3 fingerprint mismatch")
    ui = transport / "media/ui.aar"
    check(git(root, "hash-object", str(ui)) == UI_BLOB, "Public UI blob mismatch")
    verify = root / "tools/media3/official-exoplayer/verify-publication.py"
    subprocess.run(["python3", str(verify), "--check", str(transport / "media/exo")], check=True)
    subprocess.run(["bash", str(root / "tools/media3/official-exoplayer/verify-attribution.sh")], check=True)


def install_media(root, transport):
    verify_media(root, transport)
    target = root / "tools/media3/repository/androidx/media3/media3-ui/1.11.1/media3-ui-1.11.1.aar"
    check(target.parent == target.parent.resolve(strict=True), "Linked UI destination")
    check((target.parent / "media3-ui-1.11.1.pom").is_file(), "Missing tracked UI metadata")
    if os.path.lexists(target):
        check(sha(regular(target, 32 * 1024**2)) == UI, "Existing UI mismatch")
    else:
        with (transport / "media/ui.aar").open("rb") as inp, target.open("xb") as out:
            shutil.copyfileobj(inp, out)
    subprocess.run(["python3", str(root / "tools/media3/official-exoplayer/verify-publication.py"),
                    "--install", str(transport / "media/exo"), str(root / "tools/media3/repository")], check=True)
    check(sha(regular(target, 32 * 1024**2)) == UI and not git(root, "status", "--porcelain"),
          "Public inputs changed tracked source")


def stage_media(args):
    root, _ = context(args.tree)
    scratch = scratch_path(args.scratch, exists=False)
    check(not os.path.lexists(scratch), "Existing experiment scratch")
    ui, exo = P(args.ui).absolute(), P(args.exo).absolute()
    temp = canonical(os.environ["RUNNER_TEMP"])
    check(ui == temp / "full-public-media3-ui.aar" and exo == temp / "full-public-official-exoplayer",
          "Unexpected public cache transport")
    # Only genuine absence skips the optional experiment. Present invalid data
    # fails closed, and no public source build is started as a fallback.
    if not os.path.lexists(ui) or not os.path.lexists(exo):
        print("Exact public prerequisite cache absent; no compiler experiment executed.")
        output("ready", "false")
        return
    scratch.mkdir(mode=0o700)
    transport = scratch / "transport"
    transport.mkdir(mode=0o700)
    source = canonical(exo)
    subprocess.run(["python3", str(root / "tools/media3/official-exoplayer/verify-publication.py"),
                    "--check", str(source)], check=True)
    for rel, digest in media_paths(transport).items():
        original = ui if rel == "media/ui.aar" else source / GAV / P(rel).name
        original = regular(original, 32 * 1024**2)
        check(sha(original) == digest, "Public input hash mismatch")
        dest = transport / rel
        dest.parent.mkdir(parents=True, exist_ok=True)
        with original.open("rb") as inp, dest.open("xb") as out:
            shutil.copyfileobj(inp, out)
    install_media(root, transport)
    output("ready", "true")


def validate_proof_document(d, expected_context):
    check(type(d) is dict and set(d) == {"context", "toolchain", "key", "payload", "cacheReceiptSha256", "timingMs"}
          and d["context"] == expected_context, "Producer context mismatch")
    check(type(d["key"]) is str and type(d["cacheReceiptSha256"]) is str and
          re.fullmatch(r"[0-9a-f]{32}", d["key"]) and re.fullmatch(r"[0-9a-f]{64}", d["cacheReceiptSha256"]),
          "Invalid official cache key or receipt identity")
    check(type(d["timingMs"]) is dict and set(d["timingMs"]) == {"gradle", "pack"}
          and all(type(n) is int and 0 <= n <= 2_100_000 for n in d["timingMs"].values()), "Invalid producer timing")
    check(type(d["toolchain"]) is dict and type(d["payload"]) is dict and
          set(d["payload"]) == {"graph", "destination", "declared", "classes", "stubs"},
          "Invalid public compiler proof shape")
    return d


def verify_proof(transport, expected_sha, expected_context):
    files = set(media_paths(transport)) | {"cache.zip", "cache.json", "proof.json"}
    observed, directories = set(), set()
    expected_dirs = {parent.as_posix() for name in files for parent in P(name).parents if str(parent) != "."}
    for path in transport.rglob("*"):
        check(not path.is_symlink() and path == path.resolve(), "Linked transport entry")
        rel = path.relative_to(transport).as_posix()
        if path.is_dir():
            directories.add(rel)
        else:
            observed.add(rel)
    check(observed == files and directories == expected_dirs, "Unexpected or absent transport entry")
    p = regular(transport / "proof.json", MAX_DOC)
    check(re.fullmatch(r"[0-9a-f]{64}", expected_sha or "") and sha(p) == expected_sha, "Producer proof identity")
    d = load(p.read_bytes())
    validate_proof_document(d, expected_context)
    check(sha(regular(transport / "cache.json", 1024**2)) == d["cacheReceiptSha256"], "Cache receipt mismatch")
    regular(transport / "cache.zip", 512 * 1024**2)
    return d


def archive(root, mode, scratch, receipt_sha=None):
    cmd = ["python3", str(root / "scripts/ci/public-gradle-cache-archive.py"), mode,
           "--root", str(scratch / "cache"), "--archive", str(scratch / "transport/cache.zip"),
           "--receipt", str(scratch / "transport/cache.json")]
    if receipt_sha is not None:
        cmd += ["--receipt-sha", receipt_sha]
    return subprocess.check_output(cmd, text=True).strip()


def admit_replay(args):
    root, ctx = context(args.tree)
    scratch = scratch_path(args.scratch)
    transport = canonical(scratch / "transport")
    prior = verify_proof(transport, args.proof_sha, ctx)
    install_media(root, transport)
    started = time.monotonic()
    archive(root, "restore", scratch, prior["cacheReceiptSha256"])
    elapsed = round((time.monotonic() - started) * 1000)
    write(scratch / "restore-timing.json", {"ms": elapsed})
    print("Exact public checkpoint admitted before compiler setup.")


def tool_environment(root, scratch):
    java = canonical(os.environ["JAVA_HOME"])
    sdk = canonical(os.environ["ANDROID_HOME"])
    check((java / "bin/java").is_file() and (sdk / "platforms/android-37.1/android.jar").is_file(),
          "Missing exact compiler toolchain")
    home, gradle, temp = (scratch / n for n in ("home", "gradle", "tmp"))
    for path in (home, gradle, temp, home / ".android", gradle / "init.d"):
        path.mkdir(mode=0o700)
    mirror = regular(root / ".github/gradle/maven-central-mirror.init.gradle", 1024**2)
    shutil.copyfile(mirror, gradle / "init.d/00-maven-central-mirror.init.gradle")
    # Positive environment list. No Actions tokens, signing, runtime property
    # values, caller HOME, arbitrary proxy/Gradle/JAVA options or credential files.
    env = dict(HOME=str(home), PATH=f"{java}/bin:{sdk}/build-tools/36.0.0:/usr/bin:/bin",
               JAVA_HOME=str(java), ANDROID_HOME=str(sdk), ANDROID_SDK_ROOT=str(sdk),
               ANDROID_USER_HOME=str(home / ".android"), GRADLE_USER_HOME=str(gradle),
               LANG="C.UTF-8", TMPDIR=str(temp), GITHUB_ACTIONS="true",
               JAVA_TOOL_OPTIONS=f"-Duser.home={home} -Djava.io.tmpdir={temp}")
    props = subprocess.check_output([str(java / "bin/java"), "-XshowSettings:properties", "-version"],
                                    env=env, stderr=subprocess.STDOUT, text=True)
    selected = {}
    for key in ("java.specification.version", "java.vendor", "java.runtime.version"):
        rows = [line.split("=", 1)[1].strip() for line in props.splitlines()
                if line.strip().startswith(key + " =")]
        check(len(rows) == 1, "Missing Java identity")
        selected[key] = rows[0]
    check(selected["java.specification.version"] == "27" and selected["java.vendor"] == "Eclipse Adoptium",
          "Unexpected Java runtime")
    wrapper = regular(root / "gradle/wrapper/gradle-wrapper.properties", 65536)
    check("distributionSha256Sum=b2e9488498a2495d12f499d55c9a16fc48b1961ef051d384e13276e333de9f9b" in
          wrapper.read_text().splitlines(), "Unexpected Gradle distribution pin")
    version = subprocess.check_output([str(root / "gradlew"), "--version"], cwd=root, env=env,
                                      stderr=subprocess.STDOUT, text=True, timeout=180)
    check("Gradle 9.9.4" in version.splitlines() and re.search(r"(?m)^Launcher JVM:\s+27(?:[.\s])", version),
          "Unexpected Gradle/JDK")
    identity = dict(java=selected, gradle="9.9.4", wrapperPropertiesSha256=sha(wrapper),
                    wrapperJarSha256=sha(regular(root / "gradle/wrapper/gradle-wrapper.jar", 1024**2)),
                    sdkJarSha256=sha(regular(sdk / "platforms/android-37.1/android.jar", 256 * 1024**2)),
                    mirrorSha256=sha(mirror))
    return env, identity


def run_gradle(root, scratch, env, mode, expected_key):
    cache = canonical(scratch / "cache")
    guard = root / "scripts/gradle/full-public-compiler-cache.init.gradle"
    argv = [str(root / "gradlew"), *FLAGS, "--project-cache-dir", str(scratch / "project"),
            "-I", str(guard), f"-Dnuvio.realCache.mode={mode}", f"-Dnuvio.realCache.root={root}",
            f"-Dnuvio.realCache.dir={cache}", TASK]
    log = scratch / "gradle.log"
    started = time.monotonic()
    failure = None
    with log.open("x") as out:
        child = subprocess.Popen(argv, cwd=root, env=env, stdout=out, stderr=subprocess.STDOUT,
                                 start_new_session=True)
        def cancel(_signum, _frame):
            raise KeyboardInterrupt("Cancelled public compiler experiment")
        signal.signal(signal.SIGTERM, cancel)
        signal.signal(signal.SIGINT, cancel)
        try:
            active = False
            with log.open("r", encoding="utf-8", errors="strict") as reader:
                while child.poll() is None:
                    if log.stat().st_size > MAX_LOG or time.monotonic() - started > 900:
                        failure = "Public compiler bound exceeded"
                        break
                    if mode == "replay":
                        while True:
                            position = reader.tell()
                            line = reader.readline()
                            if not line.endswith("\n"):
                                reader.seek(position)
                                break
                            line = line.rstrip("\r\n")
                            if line.startswith("> Task "):
                                active = line == "> Task " + TASK
                            key = KEY.fullmatch(line)
                            if (key and key[1] != expected_key) or (active and line.startswith("Kotlin source files:")):
                                failure = "Replay cannot execute a different or cold compiler task"
                                break
                        if failure:
                            break
                    time.sleep(1)
        finally:
            if child.poll() is None:
                os.killpg(child.pid, signal.SIGTERM)
                try:
                    child.wait(15)
                except subprocess.TimeoutExpired:
                    os.killpg(child.pid, signal.SIGKILL)
                    child.wait()
    if failure is not None and mode == "replay":
        with log.open("r", encoding="utf-8", errors="strict") as reader:
            for candidate in reader:
                if candidate.rstrip("\r\n") == MARKER:
                    reasons = [candidate]
                    for _ in range(LIMIT):
                        line = reader.readline(MAX_LINE + 1)
                        if not line.endswith("\n"): break
                        reasons.append(line)
                    categories = diagnose(reasons)
                    print("STOCK PUBLIC REPLAY INVALIDATION: " + ",".join(categories))
                    break
    check(failure is None and child.returncode == 0, failure or "Public Gradle invocation failed")
    return log, round((time.monotonic() - started) * 1000)


def marker(text, prefix):
    rows = [load(line[len(prefix):]) for line in text.splitlines() if line.startswith(prefix)]
    check(len(rows) == 1, "Missing or duplicate public compiler marker")
    return rows[0]


def safe_output(root, rel):
    path = P(rel)
    check(not path.is_absolute() and path.parts and path.as_posix() == rel
          and ".." not in path.parts and "." not in path.parts, "Invalid declared output path")
    target = root / path
    build = root / "composeApp/build"
    check(target == target.resolve() and target != build and target.is_relative_to(build), "Escaped output root")
    return target


def snapshot(path, budget):
    if not os.path.lexists(path):
        return {"kind": "absent"}
    check(not path.is_symlink(), "Linked declared output")
    def file_entry(file):
        file = regular(file, 256 * 1024**2, allow_empty=True)
        budget[1] += file.stat().st_size
        check(budget[1] <= 512 * 1024**2, "Public compiler output bytes bound")
        return {"kind": "file", "bytes": file.stat().st_size, "sha256": sha(file)}
    if path.is_file():
        budget[0] += 1
        check(budget[0] <= 50000, "Public compiler output entry bound")
        return file_entry(path)
    check(path.is_dir(), "Invalid declared output")
    rows = {}
    for file in path.rglob("*"):
        budget[0] += 1
        check(budget[0] <= 50000 and not file.is_symlink() and file == file.resolve(), "Invalid output inventory")
        rows[file.relative_to(path).as_posix()] = {"kind": "dir"} if file.is_dir() else file_entry(file)
    return {"kind": "dir", "entries": rows}


def audit(root, log, mode):
    check(not os.path.lexists(root / "local.properties") and not git(root, "status", "--porcelain"),
          "Public source or runtime properties changed")
    for module in ("composeApp", "androidApp"):
        for family in ("app-version-abi", "runtime-config-abi-v1"):
            for wrong in ("host", "package", "ios-kotlin"):
                check(not os.path.lexists(root / module / "build/generated" / family / wrong), "Unexpected runtime role")
    text = regular(log, MAX_LOG).read_text(encoding="utf-8")
    check(text.count("BUILD SUCCESSFUL") == 1 and "BUILD FAILED" not in text, "Actual public compile did not pass")
    graph = marker(text, "NUVIO_FULL20_CACHE_GRAPH=")
    check(type(graph) is list and len(graph) == len(set(graph)) == 24 and TASK in graph
          and not any(p.startswith(":androidApp:") for p in graph), "Unexpected graph")
    check(text.count("NUVIO_GENERATE_COMPILER_REF_INDEX=false") == 1, "Missing compiler input proof")
    check(text.count("NUVIO_STOCK_INCREMENTAL_ENABLED=true") == 1, "Missing stock incremental input proof")
    result = marker(text, "NUVIO_FULL20_CACHE_COMPILE=")
    expected_outcome = "SUCCESS" if mode == "producer" else "FROM-CACHE"
    check(result["mode"] == mode and result["outcome"] == expected_outcome, "Wrong compiler outcome")
    keys = [match[1] for line in text.splitlines() if (match := KEY.fullmatch(line))]
    check(len(keys) == 1, "Missing or duplicate actual Gradle key")
    key = keys[0]
    verb = "Stored" if mode == "producer" else "Loaded"
    check(f"{verb} cache entry for task '{TASK}' with cache key {key}" in text, "No actual Gradle cache record")
    roots = result["declaredOutputs"]
    check(type(roots) is list and 0 < len(roots) <= 64 and len(set(roots)) == len(roots), "Declared output inventory")
    dest = safe_output(root, result["destination"])
    check(dest.is_dir() and any(dest.is_relative_to(safe_output(root, rel)) for rel in roots), "Undeclared destination")
    budget = [0, 0]
    declared = {rel: snapshot(safe_output(root, rel), budget) for rel in roots}
    classes = {}
    for path in dest.rglob("*"):
        check(not path.is_symlink() and path == path.resolve(), "Linked compiler result")
        if path.is_dir():
            continue
        rel = path.relative_to(dest).as_posix()
        check(rel.endswith((".class", ".kotlin_module")) and not rel.endswith(
            ("AppVersionBackend.class", "RuntimeConfigBackend.class")), "Wrong compiled role")
        classes[rel] = sha(regular(path, 256 * 1024**2))
    check(len(classes) > 10000, "Incomplete application class output")
    stubs = {}
    for family, name in (("app-version-abi", "AppVersionBackend"), ("runtime-config-abi-v1", "RuntimeConfigBackend")):
        jar = regular(root / "composeApp/build/generated" / family / "stub/backend.jar", 1024**2)
        expected = "com/nuvio/app/core/build/abi/" + name + ".class"
        with zipfile.ZipFile(jar) as archive_file:
            check(archive_file.namelist() == [expected] and 8 <= archive_file.getinfo(expected).file_size <= 1024**2,
                  "Wrong public stub inventory")
            data = archive_file.read(expected)
            check(data[:4] == b"\xca\xfe\xba\xbe" and data[6:8] == b"\x00\x37", "Wrong public stub class")
        stubs[family] = sha(jar)
    return key, dict(graph=sorted(graph), destination=result["destination"], declared=declared,
                     classes=classes, stubs=stubs)


def compile_public(args):
    root, ctx = context(args.tree)
    scratch = scratch_path(args.scratch)
    transport = canonical(scratch / "transport")
    verify_media(root, transport)
    prior = None
    if args.mode == "producer":
        check(args.proof_sha is None and not os.path.lexists(scratch / "cache"), "Unexpected producer cache")
        (scratch / "cache").mkdir(mode=0o700)
    else:
        prior = verify_proof(transport, args.proof_sha, ctx)
        check((scratch / "cache").is_dir() and (scratch / "restore-timing.json").is_file(), "Replay not admitted")
    check(not os.path.lexists(root / "composeApp/build/classes/kotlin/android/main"), "Old compiler result present")
    env, identity = tool_environment(root, scratch)
    if prior:
        check(identity == prior["toolchain"], "Public replay toolchain mismatch")
    log, gradle_ms = run_gradle(root, scratch, env, args.mode, prior["key"] if prior else None)
    key, payload = audit(root, log, args.mode)
    if prior:
        check(key == prior["key"] and payload == prior["payload"], "Restored actual compiler output drift")
        restore = load((scratch / "restore-timing.json").read_bytes())["ms"]
        print(f"FULL PUBLIC REPLAY PASS: actual key {key}, classes {len(payload['classes'])}, "
              f"Gradle {gradle_ms} ms, restore {restore} ms; producer Gradle {prior['timingMs']['gradle']} ms.")
        return
    started = time.monotonic()
    receipt_sha = archive(root, "pack", scratch)
    check(re.fullmatch(r"[0-9a-f]{64}", receipt_sha), "Invalid opaque cache receipt")
    timing = dict(gradle=gradle_ms, pack=round((time.monotonic() - started) * 1000))
    proof = dict(context=ctx, toolchain=identity, key=key, payload=payload, cacheReceiptSha256=receipt_sha, timingMs=timing)
    proof_sha = write(transport / "proof.json", proof)
    # Reject unexpected transport files before publishing any producer receipt.
    verify_proof(transport, proof_sha, ctx)
    output("proof_sha", proof_sha)
    output("ready", "true")
    print(f"FULL PUBLIC PRODUCER PASS: actual key {key}, classes {len(payload['classes'])}, "
          f"Gradle {timing['gradle']} ms, pack {timing['pack']} ms.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    for name in ("stage-media", "admit-replay", "compile"):
        p = sub.add_parser(name)
        p.add_argument("--tree", required=True)
        p.add_argument("--scratch", required=True)
        if name == "stage-media":
            p.add_argument("--ui", required=True)
            p.add_argument("--exo", required=True)
        else:
            p.add_argument("--proof-sha", required=name == "admit-replay")
        if name == "compile":
            p.add_argument("--mode", required=True, choices=["producer", "replay"])
    args = parser.parse_args()
    os.umask(0o077)
    {"stage-media": stage_media, "admit-replay": admit_replay, "compile": compile_public}[args.command](args)


if __name__ == "__main__":
    main()
