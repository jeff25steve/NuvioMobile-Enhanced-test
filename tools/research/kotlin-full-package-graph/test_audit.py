import json
import unittest

import audit


def src(package, imports=(), body=''):
    text = 'package ' + package + '\n' + '\n'.join('import ' + item for item in imports) + '\n' + body
    return audit.parse_source(text.encode())


class SourceGraphTest(unittest.TestCase):
    def test_header_ignores_nested_comments_and_strings_and_keeps_alias(self):
        text = '''
/* fake header
   /* nested */ import com.nuvio.app.fake.Hidden
*/
@file:Suppress("import com.nuvio.app.fake.Hidden")
package com.nuvio.app.features.one
import com.nuvio.app.features.two.Value as Other
import com.nuvio.app.features.three.*
import nuvio.composeapp.generated.resources.*
import kotlin.collections.List
fun sample() = """
import com.nuvio.app.fake.Hidden
com.nuvio.app.features.other.NoEdge
"""
fun actual() = com.nuvio.app.features.two.Value()
'''
        result = audit.parse_source(text.encode())
        self.assertEqual(result.package, 'com.nuvio.app.features.one')
        self.assertEqual(result.imports, (
            ('com.nuvio.app.features.two.Value', False, True),
            ('com.nuvio.app.features.three', True, False),
            ('nuvio.composeapp.generated.resources', True, False),
            ('kotlin.collections.List', False, False),
        ))
        self.assertEqual(result.qualified, ('com.nuvio.app.features.two.Value',))
        self.assertEqual(result.malformed_imports, 0)

    def test_explicit_graph_scc_and_uncertainty_are_distinct(self):
        p = 'com.nuvio.app.'
        rows = [
            src(p+'features.a', (p+'features.b.Value', p+'features.unknown.Symbol',
                                p+'features.c.*', p+'features.b.Value.Nested',
                                'nuvio.composeapp.generated.resources.*')),
            src(p+'features.b', (p+'features.a.Value',)),
            src(p+'features.c', (), 'fun x() = '+p+'features.a.Value()'),
            src(p+'core.leaf'),
        ]
        report = audit.analyze(rows)
        exact = report['explicit_import_lexical_subgraph']
        augmented = report['lexical_candidate_graph']
        self.assertEqual(exact['edge_count'], 2)
        self.assertEqual(set(exact['largest_components'][0]['packages']), {p+'features.a', p+'features.b'})
        self.assertEqual(augmented['edge_count'], 4)
        self.assertEqual(set(augmented['largest_components'][0]['packages']), {
            p+'features.a', p+'features.b', p+'features.c'})
        self.assertEqual(report['import_accounting']['unresolved_internal'], 1)
        self.assertEqual(report['import_accounting']['internal_wildcard_candidate'], 1)
        self.assertEqual(report['import_accounting']['internal_nested_candidate'], 1)
        self.assertEqual(report['import_accounting']['generated_resources'], 1)
        self.assertEqual(report['qualified_reference_accounting']['internal_candidate'], 1)

    def test_interface_cut_counts_direction_and_deduplicates_symbols(self):
        p = 'com.nuvio.app.'
        rows = [
            src(p+'features.a.x', (p+'features.a.y.Helper', p+'core.io.SecretSymbol')),
            src(p+'features.a.x', (p+'core.io.SecretSymbol',)),
            src(p+'features.a.y', (p+'core.io.AnotherSymbol',)),
            src(p+'features.b', (p+'features.a.x.Api',)),
            src(p+'core.io'),
        ]
        report = audit.analyze(rows)
        a = next(row for row in report['family_cut_screen'] if row['family'] == p+'features.a')
        self.assertEqual(a['outgoing_package_edges'], 2)
        self.assertEqual(a['outgoing_distinct_import_paths'], 2)
        self.assertEqual(a['incoming_package_edges'], 1)
        self.assertEqual(a['incoming_distinct_import_paths'], 1)
        self.assertNotIn('SecretSymbol', json.dumps(report))
        self.assertNotIn('AnotherSymbol', json.dumps(report))
        self.assertEqual(report, audit.analyze(list(reversed(rows))))

    def test_unparseable_package_abstains_instead_of_silent_drop(self):
        with self.assertRaises(audit.AuditError):
            audit.parse_source(b'fun missingPackage() {}')
        with self.assertRaises(audit.AuditError):
            audit.parse_source(b'package app\npackage other\n')
        with self.assertRaises(audit.AuditError):
            audit.parse_source(b'package app\n\xff')

    def test_malformed_header_import_accounted_and_no_body_imports(self):
        result = src('com.nuvio.app', ['com.nuvio.app.foo.Bad-Name'], '''
fun x() {
  val example = "import com.nuvio.app.bad.No"
}
''')
        self.assertEqual(result.malformed_imports, 1)
        self.assertEqual(result.imports, ())
        self.assertEqual(result.qualified, ())


if __name__ == '__main__':
    unittest.main()
