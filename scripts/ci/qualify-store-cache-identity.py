#!/usr/bin/env python3
"""Synthetic Store R8/capture cache identity qualification, never production cache inspection."""
import argparse
import decimal
import hashlib
import json
import os
import pathlib
import re
import shutil
import subprocess
import tempfile
import time
import unittest
import zipfile

COMPILE = ':composeApp:compileAndroidMain'
R8 = ':androidApp:minifyPlaystoreBenchmarkReleaseWithR8'
TARGETS = {COMPILE, R8}
AAR = pathlib.Path('tools/media3/repository/androidx/media3/media3-ui/1.11.1/media3-ui-1.11.1.aar')
AAR_SHA = '95fd1350d49219c612c0eac2ac81120363dc091d7b76bbc3b1d6ab62a7278cab'
HEX = r'[0-9a-f]{32,64}'
INPUT = re.compile(r"Appending input (value fingerprint|file fingerprints) for '([^']{1,160})' to build cache key: (" + HEX + r")(?: |$)")
KEY = re.compile(r"Build cache key for task '([^']+)' is (" + HEX + r")$")
IMPLEMENTATION = re.compile(r'Appending (implementation|additional implementation) to build cache key: ([A-Za-z0-9_.$]+@' + HEX + r')$')


class QualificationError(RuntimeError):
    pass


class CacheTrace:
    """Never print input hashes, raw file paths, or Gradle trace lines."""
    def __init__(self):
        self.targets = {}
        self.pending = {}
        self.implementations = 0

    def feed(self, line):
        line = line.strip()
        implementation = IMPLEMENTATION.fullmatch(line)
        if implementation:
            if implementation[1] == 'implementation':
                self.pending = {}
                self.implementations = 0
            self.pending[('implementation', str(self.implementations))] = implementation[2]
            self.implementations += 1
            return
        value = INPUT.match(line)
        if value:
            self.pending[(value[1], value[2])] = value[3]
            return
        output = 'Appending output property name to build cache key: '
        if line.startswith(output) and len(line) <= 256:
            self.pending[('output', line[len(output):])] = True
            return
        key = KEY.fullmatch(line)
        if key:
            task = key[1]
            if task in TARGETS:
                if task in self.targets or not self.implementations or not any(k[0] in ('value fingerprint', 'file fingerprints') for k in self.pending):
                    raise QualificationError('Incomplete or ambiguous target fingerprint trace')
                self.targets[task] = (key[2], dict(self.pending))
            self.pending = {}
            self.implementations = 0


def compare_fingerprints(baseline, changed):
    first_key, first = baseline
    next_key, next_ = changed
    diffs = {k for k in set(first) | set(next_) if first.get(k) != next_.get(k)}
    names = sorted({name for kind, name in diffs if kind in ('value fingerprint', 'file fingerprints')
                    and re.fullmatch(r'[A-Za-z_][A-Za-z0-9_.$-]{0,100}', name)})
    return {'same_key': first_key == next_key, 'changed_components': len(diffs),
            'changed_property_names': names[:40]}


def profile_task(text, task):
    rows = re.findall(re.escape(task) + r'</td>\s*<td class="numeric">([^<]+)</td>\s*<td>([^<]*)</td>', text)
    if len(rows) != 1 or rows[0][1].strip() not in ('', 'FROM-CACHE'):
        raise QualificationError('Expected genuine target execution or cache restoration')
    match = re.fullmatch(r'(?:(\d+)h\s*)?(?:(\d+)m\s*)?([\d,]+(?:\.\d+)?)s', rows[0][0])
    if not match:
        raise QualificationError('Unsupported profile duration')
    seconds = decimal.Decimal(int(match[1] or '0') * 3600 + int(match[2] or '0') * 60)
    seconds += decimal.Decimal(match[3].replace(',', ''))
    return rows[0][1].strip() or 'EXECUTED', round(seconds * 1000)


def digest_file(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def classes(root):
    directory = root / 'composeApp/build/classes/kotlin/android/main'
    if not directory.is_dir() or directory.is_symlink():
        raise QualificationError('Missing actual Compose compiler output')
    result = {}
    size = 0
    for path in directory.rglob('*'):
        if path.is_symlink():
            raise QualificationError('Unexpected compiler output symlink')
        if not path.is_file():
            continue
        size += path.stat().st_size
        if len(result) >= 100_000 or size > 2 * 1024**3:
            raise QualificationError('Compiler output exceeds bound')
        result[path.relative_to(directory).as_posix()] = digest_file(path)
    if len(result) < 1000:
        raise QualificationError('Incomplete class output')
    return result


def r8_outputs(root):
    mapping = root / 'androidApp/build/outputs/mapping/playstoreBenchmarkRelease/mapping.txt'
    apks = list((root / 'androidApp/build/outputs/apk/playstore/benchmarkRelease').glob('*.apk'))
    if not mapping.is_file() or mapping.is_symlink() or mapping.stat().st_size < 1000 or len(apks) != 1:
        raise QualificationError('Actual minified benchmark output missing')
    dex = {}
    with zipfile.ZipFile(apks[0]) as apk:
        entries = [e for e in apk.infolist() if re.fullmatch(r'classes(?:[2-9]|[1-9]\d+)?\.dex', e.filename)]
        if not entries or len(entries) != len({e.filename for e in entries}) or sum(e.file_size for e in entries) > 1024**3:
            raise QualificationError('Invalid benchmark DEX inventory')
        for entry in entries:
            with apk.open(entry) as stream:
                dex[entry.filename] = hashlib.file_digest(stream, 'sha256').hexdigest()
    return digest_file(mapping), dex


def seed_home(source, target, root):
    """Only dependency files and pinned wrapper; no transform, project or task caches."""
    target.mkdir()
    count = size = 0
    for name in ('caches/modules-2', 'wrapper/dists/gradle-9.9.4-bin'):
        origin = source / name
        if not origin.is_dir():
            continue
        if origin.is_symlink():
            raise QualificationError('Unsafe dependency seed')
        dest = target / name
        dest.mkdir(parents=True)
        for path in origin.rglob('*'):
            if path.is_symlink():
                raise QualificationError('Unexpected dependency seed symlink')
            if not path.is_file() or path.name.endswith(('.lock', '.lck', '.part')) or path.name == 'gc.properties':
                continue
            count += 1
            size += path.stat().st_size
            if count > 100_000 or size > 5 * 1024**3:
                raise QualificationError('Dependency seed exceeds bounds')
            copy = dest / path.relative_to(origin)
            copy.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(path, copy)
    init = target / 'init.d'
    init.mkdir()
    shutil.copyfile(root / '.github/gradle/maven-central-mirror.init.gradle', init / '00-maven-central-mirror.init.gradle')
    return count, size


def prepare(root):
    properties = root / 'local.properties'
    if properties.exists() or properties.is_symlink():
        raise QualificationError('Refusing to overwrite existing runtime properties')
    with properties.open('x', encoding='utf-8') as stream:
        stream.write('NUVIO_SUPABASE_URL=https://store-cache-qualification.example.invalid\n'
                     'NUVIO_SUPABASE_ANON_KEY=synthetic-store-cache-qualification-only\n'
                     'NUVIO_SUPABASE_FALLBACK_URL=\nSENTRY_DSN=\nTMDB_API_KEY=\n')


def safe_env(home, cache, write):
    names = ('PATH', 'HOME', 'USER', 'JAVA_HOME', 'ANDROID_HOME', 'ANDROID_SDK_ROOT', 'ANDROID_NDK_HOME',
             'ANDROID_NDK_ROOT', 'ANDROID_USER_HOME', 'CARGO_HOME', 'RUSTUP_HOME', 'CI', 'LANG', 'LC_ALL', 'TMPDIR')
    env = {name: os.environ[name] for name in names if name in os.environ}
    env.update(GRADLE_USER_HOME=str(home), NUVIO_SYNTHETIC_CACHE=str(cache), NUVIO_SYNTHETIC_WRITE='true' if write else 'false')
    return env


def run_trial(root, work, home, cache, label, *, capture, write):
    variant = 'PlaystoreNonMinifiedRelease' if capture else 'PlaystoreBenchmarkRelease'
    env = safe_env(home, cache, write)
    command = ['./gradlew', '--init-script', str(work / 'cache.gradle'),
               ':androidApp:assemble' + variant, ':baselineProfile:assemble' + variant,
               '-Pnuvio.android.distribution=playstore', '-Pnuvio.ios.distribution=appstore',
               '--build-cache', '--configuration-cache', '--console=plain', '--max-workers=1', '--profile', '--info',
               '-Dorg.gradle.caching.debug=true', '-Dorg.gradle.vfs.watch=false',
               '-Dorg.gradle.jvmargs=-Xmx6g -Xms512m -Dfile.encoding=UTF-8 -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC',
               '-Pkotlin.daemon.jvmargs=-Xmx6g -Xms1g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC']
    trace = CacheTrace()
    total = 0
    started = time.monotonic()
    print(json.dumps({'stage': label, 'begin': True}), flush=True)
    with subprocess.Popen(command, cwd=root, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT) as process:
        try:
            while line := process.stdout.readline(32 * 1024**2 + 1):
                total += len(line)
                if len(line) > 32 * 1024**2 or total > 512 * 1024**2:
                    raise QualificationError('Synthetic trace exceeds configured bounds')
                trace.feed(line.decode('utf-8', errors='replace'))
            if process.wait():
                raise QualificationError(label + ': synthetic Gradle package failed (raw trace discarded)')
        finally:
            if process.poll() is None:
                process.kill()
                process.wait()
    elapsed = round((time.monotonic() - started) * 1000)
    profiles = list((root / 'build/reports/profile').glob('profile-*.html'))
    if len(profiles) != 1 or profiles[0].stat().st_size > 16 * 1024**2:
        raise QualificationError('Missing bounded fresh Gradle profile')
    profile = profiles[0].read_text(encoding='utf-8')
    wanted = {COMPILE} if capture else TARGETS
    if not wanted <= trace.targets.keys():
        raise QualificationError('Expected target fingerprint missing; no identity claim')
    result = {task: {'status': profile_task(profile, task)[0], 'task_ms': profile_task(profile, task)[1],
                     'entry_present': (cache / trace.targets[task][0]).is_file()}
              for task in sorted(wanted)}
    outputs = classes(root)
    package = None if capture else r8_outputs(root)
    if write and any(result[task]['status'] != 'EXECUTED' or not result[task]['entry_present'] for task in wanted):
        raise QualificationError('Initial isolated task did not execute and save its cache entry')
    print(json.dumps({'stage': label, 'wall_ms': elapsed, 'tasks': result, 'class_files': len(outputs)}, sort_keys=True), flush=True)
    subprocess.run(['./gradlew', '--stop'], cwd=root, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=True)
    return trace.targets, result, outputs, package


def execute(root):
    blocked = ('NUVIO_LOCAL_PROPERTIES_BASE64', 'LOCAL_PROPERTIES_BASE64', 'RELEASE_PROPERTIES_BASE64',
               'NUVIO_SUPABASE_URL', 'NUVIO_SUPABASE_ANON_KEY', 'NUVIO_SUPABASE_FALLBACK_URL',
               'SENTRY_DSN', 'SENTRY_AUTH_TOKEN', 'SENTRY_ORG', 'SENTRY_PROJECT', 'TMDB_API_KEY', 'CONTRIBUTIONS_URL')
    if os.environ.get('GITHUB_ACTIONS') != 'true' or any(n in os.environ for n in blocked) or any(n.startswith('NUVIO_RELEASE_') for n in os.environ):
        raise QualificationError('Synthetic qualification refuses real runtime or signing configuration')
    if subprocess.check_output(['git', 'status', '--porcelain', '--untracked-files=no'], cwd=root):
        raise QualificationError('Qualification requires exact clean checkout')
    aar = root / AAR
    if not aar.is_file() or aar.is_symlink() or digest_file(aar) != AAR_SHA:
        raise QualificationError('Missing verified Media3 UI dependency')
    original_home = pathlib.Path(os.environ.get('GRADLE_USER_HOME', str(pathlib.Path.home() / '.gradle')))
    with tempfile.TemporaryDirectory(prefix='nuvio-store-cache-') as name:
        work = pathlib.Path(name)
        cache = work / 'synthetic-task-cache'
        cache.mkdir()
        (work / 'cache.gradle').write_text(
            "gradle.settingsEvaluated { settings ->\n"
            "  if (settings.buildCache.remote != null) throw new GradleException('Remote cache forbidden')\n"
            "  settings.buildCache.local {\n"
            "    directory = new File(System.getenv('NUVIO_SYNTHETIC_CACHE'))\n"
            "    push = System.getenv('NUVIO_SYNTHETIC_WRITE') == 'true'\n"
            "  }\n}\n", encoding='utf-8')
        baseline_home = work / 'baseline-home'
        count, size = seed_home(original_home, baseline_home, root)
        print(json.dumps({'baseline_dependency_files': count, 'baseline_dependency_bytes': size}), flush=True)
        prepare(root)
        try:
            first = run_trial(root, work, baseline_home, cache, 'r8-baseline', capture=False, write=True)
            entries = {task: digest_file(cache / first[0][task][0]) for task in TARGETS}
            for label, capture in (('r8-relocated', False), ('capture-relocated', True)):
                checkout = work / label
                home = work / (label + '-home')
                if shutil.disk_usage(work).free < 5 * 1024**3:
                    raise QualificationError('Insufficient free space before isolated trial')
                seed_started = time.monotonic()
                count, size = seed_home(baseline_home, home, root)
                subprocess.run(['git', 'worktree', 'add', '--detach', str(checkout), 'HEAD'], cwd=root, check=True,
                               stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                try:
                    target = checkout / AAR
                    target.parent.mkdir(parents=True, exist_ok=True)
                    if target.exists() or target.is_symlink():
                        raise QualificationError('Unexpected Media3 output in fresh checkout')
                    shutil.copyfile(aar, target)
                    prepare(checkout)
                    print(json.dumps({'stage': label, 'seed_files': count, 'seed_bytes': size,
                                      'setup_ms': round((time.monotonic() - seed_started) * 1000)}), flush=True)
                    next_ = run_trial(checkout, work, home, cache, label, capture=capture, write=False)
                    comparisons = {task: compare_fingerprints(first[0][task], next_[0][task])
                                   for task in sorted(next_[1])}
                    unchanged = all((cache / first[0][task][0]).is_file() and
                                    digest_file(cache / first[0][task][0]) == digest for task, digest in entries.items())
                    print(json.dumps({'stage': label, 'fingerprint_comparison': comparisons,
                                      'baseline_entries_unchanged': unchanged,
                                      'compose_classes_exact': first[2] == next_[2],
                                      'r8_mapping_and_dex_exact': None if capture else first[3] == next_[3]}, sort_keys=True), flush=True)
                finally:
                    subprocess.run(['git', 'worktree', 'remove', '--force', str(checkout)], cwd=root, check=True,
                                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                    shutil.rmtree(home)
        finally:
            (root / 'local.properties').unlink(missing_ok=True)


class Tests(unittest.TestCase):
    def test_trace_associates_only_target_task_and_reports_names_not_hashes(self):
        def fixture(value, key):
            lines = [
                'Appending implementation to build cache key: SomeTask@' + 'a' * 32,
                "Appending input value fingerprint for 'compilerOptions' to build cache key: " + value,
                "Appending input file fingerprints for 'sources' to build cache key: " + 'c' * 32 + ' - RELATIVE_PATH{/synthetic=ignored}',
                'Appending output property name to build cache key: destinationDirectory',
                f"Build cache key for task '{COMPILE}' is {key}",
                'Appending implementation to build cache key: OtherTask@' + 'd' * 32,
                "Appending input value fingerprint for 'unrelated' to build cache key: " + 'e' * 32,
                "Build cache key for task ':other' is " + 'f' * 32,
            ]
            t = CacheTrace()
            for line in lines:
                t.feed(line)
            return t.targets[COMPILE]
        baseline = fixture('1' * 32, '2' * 32)
        changed = fixture('3' * 32, '4' * 32)
        report = compare_fingerprints(baseline, changed)
        self.assertEqual({'same_key': False, 'changed_components': 1,
                          'changed_property_names': ['compilerOptions']}, report)
        self.assertNotIn('2' * 32, str(report))
        self.assertNotIn('/synthetic', str(report))
        self.assertEqual(0, compare_fingerprints(baseline, baseline)['changed_components'])

    def test_profile_distinguishes_executed_and_cached_tasks(self):
        sample = f'<td>{COMPILE}</td><td class="numeric">4m54.180s</td><td></td>'
        self.assertEqual(('EXECUTED', 294180), profile_task(sample, COMPILE))
        sample = f'<td>{R8}</td><td class="numeric">2.253s</td><td>FROM-CACHE</td>'
        self.assertEqual(('FROM-CACHE', 2253), profile_task(sample, R8))

    def test_seed_never_copies_task_or_transform_cache_or_gradle_properties(self):
        with tempfile.TemporaryDirectory() as name:
            work = pathlib.Path(name)
            source = work / 'source'
            checkout = work / 'checkout'
            mirror = checkout / '.github/gradle/maven-central-mirror.init.gradle'
            mirror.parent.mkdir(parents=True)
            mirror.write_text('reviewed mirror fixture')
            for path in ('caches/modules-2/dependency.jar', 'caches/build-cache-1/private',
                         'caches/9.9.4/transforms/private', 'gradle.properties',
                         'wrapper/dists/gradle-9.9.4-bin/gradle', 'caches/modules-2/ignored.lock'):
                target = source / path
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(b'local synthetic')
            home = work / 'fresh'
            self.assertEqual((2, 30), seed_home(source, home, checkout))
            self.assertEqual({'caches/modules-2/dependency.jar', 'wrapper/dists/gradle-9.9.4-bin/gradle',
                              'init.d/00-maven-central-mirror.init.gradle'},
                             {p.relative_to(home).as_posix() for p in home.rglob('*') if p.is_file()})

    def test_gradle_child_does_not_inherit_runtime_or_credential_environment(self):
        from unittest.mock import patch
        with patch.dict(os.environ, {'PATH': '/synthetic/bin', 'NUVIO_LOCAL_PROPERTIES_BASE64': 'unused',
                                     'GITHUB_TOKEN': 'unused', 'SENTRY_AUTH_TOKEN': 'unused'}, clear=True):
            env = safe_env(pathlib.Path('/synthetic/home'), pathlib.Path('/synthetic/cache'), False)
        self.assertEqual({'PATH': '/synthetic/bin', 'GRADLE_USER_HOME': '/synthetic/home',
                          'NUVIO_SYNTHETIC_CACHE': '/synthetic/cache', 'NUVIO_SYNTHETIC_WRITE': 'false'}, env)

    def test_incomplete_or_duplicate_target_fingerprints_are_rejected(self):
        t = CacheTrace()
        with self.assertRaises(QualificationError):
            t.feed(f"Build cache key for task '{COMPILE}' is " + 'a' * 32)
        t = CacheTrace()
        for _ in range(2):
            t.feed('Appending implementation to build cache key: SomeTask@' + 'a' * 32)
            t.feed("Appending input value fingerprint for 'source' to build cache key: " + 'b' * 32)
            if _ == 0:
                t.feed(f"Build cache key for task '{COMPILE}' is " + 'c' * 32)
            else:
                with self.assertRaises(QualificationError):
                    t.feed(f"Build cache key for task '{COMPILE}' is " + 'd' * 32)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument('--self-test', action='store_true')
    mode.add_argument('--run', action='store_true')
    args = parser.parse_args()
    if args.self_test:
        unittest.main(argv=[__file__])
    else:
        execute(pathlib.Path(__file__).resolve().parents[2])
