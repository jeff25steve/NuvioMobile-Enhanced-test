import importlib.util,pathlib,unittest,tempfile,shutil,subprocess,sys,os
P=pathlib.Path
p=P(__file__).resolve().parents[1]/'ci/icon-pair-full.py'
spec=importlib.util.spec_from_file_location('pair',p);m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
class Driver(unittest.TestCase):
 def test_sentry_skip(self):
  good='> Task '+m.UPLOAD+'\n> skipping upload.\nBUILD SUCCESSFUL'
  m.sentry_skip(good)
  for bad in ['> skipping upload.',good+'\n> Task '+m.UPLOAD,good.replace('> skipping upload.','upload attempted'),'> Task '+m.UPLOAD+'\n> Task :x\n> skipping upload.']:
   with self.assertRaises(ValueError):m.sentry_skip(bad)
 def test_path(self):
  with tempfile.TemporaryDirectory() as t:
   root=P(t);f=root/'classes';f.mkdir();self.assertEqual(m.class_path(root,{'destination':'classes'}),f)
   for x in ('../outside','/absolute'):
    with self.assertRaises(ValueError):m.class_path(root,{'destination':x})
 def test_no_bytecode_dirty_worktree(self):
  with tempfile.TemporaryDirectory() as t:
   root=P(t);source=p.parent
   for name in ('icon-pair-full.py','icon_pair_contract.py','icon_subset_helper.py','stage_b_contract.py'):shutil.copyfile(source/name,root/name)
   def git(*args):return subprocess.check_output(['git','-c','core.excludesFile=/dev/null','-C',str(root),*args],stderr=subprocess.DEVNULL)
   git('init','-q');git('add','.');git('-c','user.name=Research','-c','user.email=research@example.invalid','commit','-qm','fixture')
   env=dict(os.environ,PYTHONPATH=str(root),PYTHONDONTWRITEBYTECODE='1')
   subprocess.run([sys.executable,'-c','import icon_pair_contract, icon_subset_helper, stage_b_contract'],cwd=root,env=env,check=True,capture_output=True,timeout=30)
   self.assertEqual(git('status','--porcelain','--untracked-files=all'),b'')
   self.assertFalse((root/'__pycache__').exists())
 def test_actual_compilation_api_guard(self):
  guard=(P(__file__).resolve().parents[2]/'scripts/gradle/icon-pair-full.init.gradle').read_text()
  for required in ("compilations.getByName('main')","compilation.compileTaskProvider.name!='compileAndroidMain'","compilation.compileDependencyConfigurationName!='androidCompileClasspath'","cfg.incoming.resolutionResult","'compose-compile':composeCompileConfiguration"):
   self.assertIn(required,guard)
  self.assertNotIn('androidMainCompileClasspath',guard)
  self.assertIn("shutil.disk_usage(scratch).free<5*1024**3",p.read_text())
 def test_exact_live_diagnostics(self):
  for mode,count in [('off',147),('on',165)]:
   modules=[] if mode=='off' else sorted(m.contract.MODULE+x for x in m.contract.MODULE_TASKS)
   good='\n'.join(['ICON_PAIR_STAGE='+x for x in m.STAGES]+['ICON_PAIR_GRAPH_COUNT='+str(count)+',0,'+str(len(modules))]+['ICON_PAIR_MODULE='+x for x in modules]+['ICON_PAIR_ADMITTED='+str(count)])
   self.assertEqual(m.diagnose(good,mode,0)['graph'],[count,0,len(modules)])
   with self.assertRaises(ValueError):m.diagnose(good.replace('ICON_PAIR_STAGE=sentry',''),mode,0)
   with self.assertRaises(ValueError):m.diagnose(good+'\nICON_PAIR_EXTRA_SHA='+'a'*64,mode,0)
  row=m.diagnose('ICON_PAIR_STAGE=invocation\nICON_PAIR_STAGE=settings\nICON_PAIR_REJECT=graph_delta\nprivate-value', 'off',1)
  self.assertEqual(row['code'],'graph_delta');self.assertNotIn('private-value',str(row))
 def test_workflow(self):
  text=(P(__file__).resolve().parents[2]/'.github/workflows/research-material-icon-paired-full.yml').read_text()
  for required in ('18460487049','18460159312','53284286258','digest-mismatch: error','platforms;android-37.1','ndk;28.2.13676358','test_icon_pair_driver.py',"PYTHONDONTWRITEBYTECODE: '1'"):self.assertIn(required,text)
  for forbidden in ('actions/upload-artifact@','actions/cache@','secrets.','pull_request:','workflow_dispatch:'):self.assertNotIn(forbidden,text)
if __name__=='__main__':unittest.main()
