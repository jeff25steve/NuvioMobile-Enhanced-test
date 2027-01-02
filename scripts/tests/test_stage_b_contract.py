import os,pathlib,stat,tempfile,unittest
import stage_b_contract as s
class Contract(unittest.TestCase):
 def test_stock_flags_no_research_overrides(self):
  flags=s.task_args("compile")
  self.assertEqual(flags[-1],":composeApp:compileAndroidMain")
  self.assertEqual(s.task_args("package")[-2:],list(s.PACKAGE_TASKS))
  self.assertEqual(flags.count("--no-build-cache"),1)
  self.assertIn("--no-configuration-cache",flags);self.assertIn("--no-daemon",flags)
  self.assertFalse(any("kotlin.incremental" in x or "compiler.execution.strategy" in x or "generateCompilerRefIndex" in x or x=="--configure-on-demand" for x in flags))
  self.assertNotIn("--build-cache",flags)
  with self.assertRaises(ValueError):s.task_args("release")
 def test_all_twenty_synthetic_values_change_exact_distributions_stay(self):
  a=dict(x.split(b"=",1) for x in s.fixture("a").splitlines());b=dict(x.split(b"=",1) for x in s.fixture("b").splitlines())
  self.assertEqual(len(a),22);self.assertEqual(a.keys(),b.keys())
  self.assertEqual({k for k in a if a[k]==b[k]},{b"NUVIO_ANDROID_DISTRIBUTION",b"NUVIO_IOS_DISTRIBUTION"})
  for values in (a,b):
   for k,v in values.items():
    if v.startswith(b"https://"):self.assertIn(b"example.invalid",v)
  with self.assertRaises(ValueError):s.fixture("real")
 def test_fixture_exclusive_and_exact_atomic_transition(self):
  with tempfile.TemporaryDirectory() as d:
   p=pathlib.Path(d);s.create_fixture(p,"a");self.assertEqual(stat.S_IMODE((p/"local.properties").stat().st_mode),0o600)
   with self.assertRaises(FileExistsError):s.create_fixture(p,"a")
   s.advance_fixture(p);s.verify_fixture(p,"b")
   with self.assertRaises(ValueError):s.advance_fixture(p)
   self.assertEqual(list(p.iterdir()),[p/"local.properties"])
 def test_fixture_rejects_linked_or_modified_values(self):
  with tempfile.TemporaryDirectory() as d:
   p=pathlib.Path(d);outside=p/"other";outside.write_bytes(s.fixture("a"));(p/"local.properties").symlink_to(outside)
   with self.assertRaises(OSError):s.advance_fixture(p)
   self.assertEqual(outside.read_bytes(),s.fixture("a"))
   (p/"local.properties").unlink();s.create_fixture(p,"a");(p/"local.properties").write_bytes(s.fixture("a")+b"x")
   with self.assertRaises(ValueError):s.advance_fixture(p)
if __name__=="__main__":unittest.main()
