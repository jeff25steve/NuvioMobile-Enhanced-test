import unittest
from stock_invalidation import diagnose,MARKER,CATEGORIES
class Contract(unittest.TestCase):
 def test_known_actual_property_categories_only(self):
  got=diagnose([MARKER,"  Value of input property 'generateCompilerRefIndex$kotlin_gradle_plugin_common' has changed for task ':composeApp:compileAndroidMain'.","  Input property 'classpathSnapshotProperties.classpath' file /private/KEY has changed.","  Input property 'sources' file /private/other has changed.","  Output property 'destinationDirectory' file /private/classes has been removed."])
  self.assertEqual(got,("classpath_snapshot","compiler_reference_index","declared_outputs","source_inputs"))
 def test_unknown_never_echoes_value_or_name(self):
  got=diagnose([MARKER,"  Value of input property 'private_SECRET_KEY' has changed from 'secret42' to 'secret43'.","  PRIVATE_SENTINEL path=/private/key","  Input property 'sourceFiles.private_TOKEN' file /secret/credential has changed."])
  self.assertEqual(got,("other_unclassified","source_inputs"))
  self.assertTrue(set(got)<=CATEGORIES)
  for forbidden in ("private_SECRET_KEY","secret42","PRIVATE_SENTINEL","credential","private_TOKEN"):
   self.assertNotIn(forbidden,str(got))
 def test_exact_task_and_stop_on_next_task(self):
  self.assertEqual(diagnose(["Task ':other:compileAndroidMain' is not up-to-date because:","  No history is available."]),())
  self.assertEqual(diagnose([MARKER,"  No history is available.","> Task :other:task","  Value of input property 'compilerOptions' has changed."]),("task_history",))
 def test_bounded_and_unknown_marker_only(self):
  self.assertEqual(diagnose([MARKER]),("other_unclassified",))
  self.assertEqual(diagnose([MARKER,"  "+"x"*5000]),("other_unclassified",))
  self.assertEqual(diagnose([MARKER]+["  no detail"]*16+["  Value of input property 'compilerOptions' has changed."]),("other_unclassified",))
 def test_implementation_and_failure(self):
  self.assertEqual(diagnose([MARKER,"  Class path of task ':composeApp:compileAndroidMain' has changed from PRIVATE to OTHER.","  Task has failed previously."]),("implementation","previous_failure"))
if __name__=="__main__":unittest.main()
