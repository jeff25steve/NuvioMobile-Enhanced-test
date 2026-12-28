#!/usr/bin/env python3
"""Read-only lexical Full Kotlin package graph; not Kotlin semantic resolution."""
import argparse
from collections import Counter, defaultdict
from dataclasses import dataclass
import json
from pathlib import Path
import re
import stat
import subprocess
import sys

ROOTS = tuple(
    'composeApp/src/' + name + '/kotlin'
    for name in ('commonMain', 'androidMain', 'androidFull', 'fullCommonMain')
)
APP = 'com.nuvio.app'
IDENT = r'[A-Za-z_][A-Za-z0-9_]*'
NAME = IDENT + r'(?:\.' + IDENT + ')*'
PACKAGE = re.compile(r'package\s+(' + NAME + r')\s*;?')
IMPORT = re.compile(r'import\s+(' + NAME + r')(\.\*)?(?:\s+as\s+' + IDENT + r')?\s*;?')
ALIAS = re.compile(r'\s+as\s+' + IDENT + r'\s*;?$')
QUALIFIED = re.compile(r'(?<![\w.])com\.nuvio\.app(?:\.' + IDENT + r')+')
MAX_FILES = 5000
MAX_BYTES = 64 * 1024 * 1024
MAX_PACKAGES = 1000
TOP_COMPONENTS = 8
TOP_FAMILIES = 30


class AuditError(Exception):
    """Fixed diagnostic only; never includes source text or file paths."""


@dataclass(frozen=True)
class Source:
    package: str
    imports: tuple
    qualified: tuple
    malformed_imports: int
    size_bytes: int
    lines: int


def strip_noncode(text):
    """Mask comments and strings while preserving line positions.

    Lexical only: interpolation bodies are intentionally not resolved and
    escaped/backtick identifiers may be skipped from the recognized graph.
    """
    out = list(text)
    size = len(text)

    def mask(start, end):
        for index in range(start, end):
            if out[index] not in '\r\n':
                out[index] = ' '

    index = 0
    while index < size:
        if text.startswith('//', index):
            end = text.find('\n', index + 2)
            end = size if end < 0 else end
            mask(index, end)
            index = end
        elif text.startswith('/*', index):
            start = index
            index += 2
            depth = 1
            while index < size and depth:
                if text.startswith('/*', index):
                    depth += 1
                    index += 2
                elif text.startswith('*/', index):
                    depth -= 1
                    index += 2
                else:
                    index += 1
            mask(start, index)
        elif text.startswith('"""', index):
            end = text.find('"""', index + 3)
            end = size if end < 0 else end + 3
            mask(index, end)
            index = end
        elif text[index] in ('"', "'"):
            start = index
            quote = text[index]
            index += 1
            while index < size:
                if text[index] == '\\':
                    index = min(size, index + 2)
                elif text[index] == quote:
                    index += 1
                    break
                elif text[index] in '\r\n':
                    break
                else:
                    index += 1
            mask(start, index)
        else:
            index += 1
    return ''.join(out)


def parse_source(data):
    try:
        text = data.decode('utf-8')
    except UnicodeError:
        raise AuditError('non-UTF8 tracked Kotlin input') from None
    lines = strip_noncode(text).splitlines()
    package_header = next(((i, PACKAGE.fullmatch(line.strip()))
                           for i, line in enumerate(lines) if re.match(r'^\s*package(?:\s|$)', line)), None)
    if package_header is None or package_header[1] is None:
        raise AuditError('unrecognized package declaration')
    package_index, match = package_header
    package = match.group(1)
    imports = []
    malformed = 0
    body_index = len(lines)
    for i in range(package_index + 1, len(lines)):
        line = lines[i].strip()
        if not line:
            continue
        if re.match(r'^package(?:\s|$)', line):
            raise AuditError('ambiguous package declaration in source header')
        if not re.match(r'^import(?:\s|$)', line):
            body_index = i
            break
        item = IMPORT.fullmatch(line)
        if item is None:
            malformed += 1
        else:
            imports.append((item.group(1), item.group(2) is not None, bool(ALIAS.search(line))))
    qualified = tuple(QUALIFIED.findall('\n'.join(lines[body_index:])))
    return Source(package, tuple(imports), qualified, malformed, len(data), len(text.splitlines()))


def target_package(path, packages):
    """Exact containing package of a simple import, or candidate nested scope.

    We cannot resolve member imports, star scope or extension call targets
    semantically. Do not treat unknown lowercase package suffixes as root-app
    class imports just because com.nuvio.app itself exists.
    """
    parts = path.split('.')
    direct = '.'.join(parts[:-1])
    if direct in packages:
        return direct, True
    for end in range(len(parts) - 2, 0, -1):
        prefix = '.'.join(parts[:end])
        if prefix in packages:
            if parts[end][:1].isupper():
                return prefix, False
            break
    return None, False


def components(graph):
    """Deterministic iterative Kosaraju, bounded by the package inventory."""
    seen, order = set(), []
    for node in sorted(graph):
        if node in seen:
            continue
        stack = [(node, False)]
        while stack:
            current, expanded = stack.pop()
            if expanded:
                order.append(current)
                continue
            if current in seen:
                continue
            seen.add(current)
            stack.append((current, True))
            stack.extend((other, False) for other in sorted(graph[current], reverse=True)
                         if other not in seen)
    reverse = {node: set() for node in graph}
    for node, targets in graph.items():
        for other in targets:
            reverse[other].add(node)
    seen.clear()
    result = []
    for node in reversed(order):
        if node in seen:
            continue
        group, stack = [], [node]
        seen.add(node)
        while stack:
            current = stack.pop()
            group.append(current)
            for other in sorted(reverse[current], reverse=True):
                if other not in seen:
                    seen.add(other)
                    stack.append(other)
        result.append(tuple(sorted(group)))
    return result


def summarize_graph(graph, inventory):
    groups = components(graph)
    index = {pkg: i for i, group in enumerate(groups) for pkg in group}
    dag = {i: set() for i in range(len(groups))}
    for source, targets in graph.items():
        for target in targets:
            if index[source] != index[target]:
                dag[index[source]].add(index[target])
    def row(i):
        group = groups[i]
        return {
            'package_count': len(group),
            'packages': list(group[:12]),
            'files': sum(inventory[p]['files'] for p in group),
            'source_bytes': sum(inventory[p]['source_bytes'] for p in group),
            'outgoing_component_edges': len(dag[i]),
        }
    order = sorted(range(len(groups)), key=lambda i: (
        -sum(inventory[p]['source_bytes'] for p in groups[i]), groups[i]))
    leaves = [i for i in order if not dag[i]]
    return {
        'edge_count': sum(len(targets) for targets in graph.values()),
        'component_count': len(groups),
        'cyclic_component_count': sum(len(group) > 1 for group in groups),
        'condensation_edge_count': sum(len(targets) for targets in dag.values()),
        'largest_components': [row(i) for i in order[:TOP_COMPONENTS]],
        'outgoing_leaf_component_count': len(leaves),
        'outgoing_leaf_source_bytes': sum(inventory[p]['source_bytes'] for i in leaves for p in groups[i]),
        'largest_outgoing_leaf_components': [row(i) for i in leaves[:TOP_COMPONENTS]],
    }


def family(package):
    parts = package.split('.')
    if package == APP:
        return APP
    if package.startswith(APP + '.'):
        if len(parts) >= 5 and parts[3] in ('features', 'core'):
            return '.'.join(parts[:5])
        return '.'.join(parts[:4])
    return '.'.join(parts[:3])


def cut_rows(inventory, graph, candidate, symbols, uncertain, total_bytes):
    families = defaultdict(set)
    for package in inventory:
        families[family(package)].add(package)
    rows = []
    for name, members in families.items():
        out_edges = {(p, q) for p in members for q in graph[p] if q not in members}
        in_edges = {(p, q) for p, targets in graph.items() if p not in members for q in targets if q in members}
        candidate_out = {(p, q) for p in members for q in candidate[p] if q not in members}
        candidate_in = {(p, q) for p, targets in candidate.items() if p not in members for q in targets if q in members}
        size = sum(inventory[p]['source_bytes'] for p in members)
        rows.append({
            'family': name,
            'packages': len(members),
            'files': sum(inventory[p]['files'] for p in members),
            'source_bytes': size,
            'tracked_source_share_basis_points': 10000 * size // total_bytes,
            'outgoing_package_edges': len(out_edges),
            'incoming_package_edges': len(in_edges),
            'outgoing_distinct_import_paths': len(set().union(*(symbols[e] for e in out_edges))),
            'incoming_distinct_import_paths': len(set().union(*(symbols[e] for e in in_edges))),
            'candidate_outgoing_package_edges': len(candidate_out),
            'candidate_incoming_package_edges': len(candidate_in),
            'unresolved_or_candidate_occurrences_in_family': sum(uncertain[p] for p in members),
        })
    return sorted(rows, key=lambda row: (-row['source_bytes'], row['family']))[:TOP_FAMILIES]


def analyze(sources):
    rows = list(sources)
    total_bytes = sum(row.size_bytes for row in rows)
    if not rows or len(rows) > MAX_FILES or not 0 < total_bytes <= MAX_BYTES:
        raise AuditError('tracked input inventory out of bounds')
    inventory = defaultdict(Counter)
    for row in rows:
        inventory[row.package].update(files=1, source_bytes=row.size_bytes, lines=row.lines)
    if len(inventory) > MAX_PACKAGES:
        raise AuditError('package inventory out of bounds')
    packages = set(inventory)
    exact = {p: set() for p in packages}
    candidate = {p: set() for p in packages}
    symbols = defaultdict(set)
    imports = Counter()
    qualified = Counter()
    uncertain = Counter()

    def edge(graph, source, target):
        if source != target:
            graph[source].add(target)

    def classify_external(path):
        if path.startswith('nuvio.composeapp.generated.resources'):
            return 'generated_resources'
        if path.startswith(APP + '.') or path == APP:
            return 'unresolved_internal'
        return 'external_or_untracked'

    for row in rows:
        imports['malformed'] += row.malformed_imports
        uncertain[row.package] += row.malformed_imports
        for path, wildcard, alias in row.imports:
            imports['parsed'] += 1
            imports['aliases'] += int(alias)
            target, direct = ((path, False) if wildcard and path in packages
                              else target_package(path, packages))
            if target is None:
                kind = classify_external(path)
                imports[kind] += 1
                uncertain[row.package] += int(kind == 'unresolved_internal')
            elif target == row.package:
                imports['same_package'] += 1
            elif wildcard:
                imports['internal_wildcard_candidate'] += 1
                uncertain[row.package] += 1
                edge(candidate, row.package, target)
            elif not direct:
                imports['internal_nested_candidate'] += 1
                uncertain[row.package] += 1
                edge(candidate, row.package, target)
            else:
                imports['internal_explicit_direct'] += 1
                edge(exact, row.package, target)
                edge(candidate, row.package, target)
                symbols[(row.package, target)].add(path)
        for path in row.qualified:
            qualified['recognized'] += 1
            target, _ = target_package(path, packages)
            if target is None:
                qualified['unresolved_internal'] += 1
                uncertain[row.package] += 1
            elif target == row.package:
                qualified['same_package'] += 1
            else:
                qualified['internal_candidate'] += 1
                uncertain[row.package] += 1
                edge(candidate, row.package, target)
    return {
        'scope': 'tracked Full commonMain/androidMain/androidFull/fullCommonMain Kotlin only',
        'limits': [
            'Recognized direct imports are a lower-bound subgraph of this lexical candidate graph, not of semantic dependency edges; unused imports can overstate actual calls.',
            'Nested/wildcard imports and app-qualified body expressions add only candidate edges; unresolved, implicit and interpolated references are not semantically resolved.',
            'Packages group same-package files conservatively; neither graph proves a compilable module boundary or a minimal interface cut.',
            'Generated Kotlin, dependency classpaths, compiler plugins, iOS/Store/test sources and actual compiler costs are excluded.',
            'Raw source bytes/lines and distinct imported paths are static proxies, not elapsed time, runtime code or guaranteed savings.',
        ],
        'tracked_files': len(rows),
        'tracked_source_bytes': total_bytes,
        'tracked_lines': sum(row.lines for row in rows),
        'packages': len(packages),
        'import_accounting': dict(sorted(imports.items())),
        'qualified_reference_accounting': dict(sorted(qualified.items())),
        'explicit_import_lexical_subgraph': summarize_graph(exact, inventory),
        'lexical_candidate_graph': summarize_graph(candidate, inventory),
        'family_cut_screen': cut_rows(inventory, exact, candidate, symbols, uncertain, total_bytes),
    }


def tracked_sources(root):
    root = root.resolve(strict=True)
    data = subprocess.check_output(['git', '-C', str(root), 'ls-files', '-z', '--', *ROOTS])
    try:
        names = [name for name in data.decode('utf-8').split('\0') if name.endswith('.kt')]
    except UnicodeError:
        raise AuditError('non-UTF8 tracked path') from None
    if len(names) != len(set(names)) or len(names) > MAX_FILES:
        raise AuditError('invalid tracked source inventory')
    rows, total = [], 0
    for name in sorted(names):
        if not any(name.startswith(prefix + '/') for prefix in ROOTS):
            raise AuditError('file outside allowed source roots')
        path = root / name
        info = path.lstat()
        if not stat.S_ISREG(info.st_mode) or not path.resolve(strict=True).is_relative_to(root):
            raise AuditError('unexpected linked or nonregular source input')
        total += info.st_size
        if total > MAX_BYTES:
            raise AuditError('tracked input bytes exceed bound')
        body = path.read_bytes()
        if len(body) != info.st_size:
            raise AuditError('tracked source changed while reading')
        rows.append(parse_source(body))
    return rows


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--root', type=Path, required=True)
    parser.add_argument('--base', required=True)
    args = parser.parse_args()
    if not re.fullmatch(r'[0-9a-f]{40}', args.base):
        raise AuditError('invalid pinned source revision')
    report = analyze(tracked_sources(args.root))
    report['source_base'] = args.base
    print(json.dumps(report, indent=2, sort_keys=True))


if __name__ == '__main__':
    try:
        main()
    except (AuditError, OSError, subprocess.SubprocessError) as error:
        print('FAIL: ' + (str(error) if isinstance(error, AuditError) else 'read-only source inventory failed'), file=sys.stderr)
        raise SystemExit(1)
