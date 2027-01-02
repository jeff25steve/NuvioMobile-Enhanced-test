import importlib.util,pathlib,unittest,json
P=pathlib.Path
p=P(__file__).resolve().parents[1]/'ci/icon-pair-dry.py'
spec=importlib.util.spec_from_file_location('dry',p);m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
class Dry(unittest.TestCase):
 def success(self,mode,extra=()):
  graph=sorted(m.OFF_GRAPH+list(extra))
  return '\n'.join(['ICON_DRY_STAGE=invocation','ICON_DRY_STAGE=settings',f'ICON_DRY_GRAPH={len(graph)},0,{len(extra)}',*['ICON_DRY_MODULE='+x for x in extra],*[f'ICON_DRY_STAGE={x}' for x in m.STAGES[2:]],f'ICON_DRY_ADMITTED={len(graph)}',*[x+' SKIPPED' for x in graph],'BUILD SUCCESSFUL in 1s'])
 def test_off(self):
  self.assertEqual(m.diagnose(self.success('off'),0,'off')['graph'],[147,0,0])
  self.assertTrue(all(m.task_id(x) for x in m.BRACKETS))
  self.assertFalse(m.task_id(':androidApp:buildCMakeRelWithDebInfo[x86]'))
  with self.assertRaises(ValueError):m.diagnose(self.success('off').replace('[arm64-v8a]',''),0,'off')
 def test_on(self):
  extra=[m.MODULE+'compileAndroidMain',m.MODULE+'extractSelectedMaterialIcons']
  self.assertEqual(m.diagnose(self.success('on',extra),0,'on')['graph'],[149,0,2])
  with self.assertRaises(ValueError):m.diagnose(self.success('on',extra[:1]),0,'on')
 def test_stage_and_error(self):
  text='ICON_DRY_STAGE=invocation\nICON_DRY_STAGE=settings\nICON_DRY_GRAPH=147,1,1\nICON_DRY_MISSING=0\nICON_DRY_EXTRA_SHA='+'a'*64+'\nICON_DRY_REJECT=graph_delta\norg.gradle.api.UnknownPropertyException private SECRET\n'
  d=m.diagnose(text,1,'off');self.assertEqual(d['stage'],'settings');self.assertEqual(d['exceptionClasses'],['UnknownPropertyException']);self.assertNotIn('SECRET',json.dumps(d))
  with self.assertRaises(ValueError):m.diagnose('ICON_DRY_STAGE=kmp',1,'off')
 def test_no_actual_execution(self):
  with self.assertRaises(ValueError):m.diagnose(self.success('off')+'\n> Task :composeApp:compileAndroidMain',0,'off')
 def test_workflow_dry_only(self):
  text=(P(__file__).resolve().parents[2]/'.github/workflows/research-material-icon-paired-full.yml').read_text()
  self.assertIn('icon-pair-dry.py',text);self.assertNotIn('icon-pair-full.py compile',text);self.assertIn('github.run_attempt == 1',text)
if __name__=='__main__':unittest.main()
