import tempfile,pathlib,zipfile,unittest,stat
import package_contract as p
class Contract(unittest.TestCase):
 def test_graph(self):
  self.assertTrue(p.graph_admitted(list(reversed(p.GRAPH))))
  for bad in [p.GRAPH[:-1],p.GRAPH+[p.COMPILE],p.GRAPH+[":composeApp:testAndroidHostTest"],p.GRAPH+[":androidApp:assemblePlaystoreRelease"]]:
   with self.assertRaises(ValueError):p.graph_admitted(bad)
 def test_receipt(self):
  d=dict(graph=p.GRAPH,compile="UP-TO-DATE",runtime_backend="EXECUTED",r8="EXECUTED",closure="EXACT_ONE_BACKEND",sentry_upload=False,same_compiler_bytes=True)
  self.assertTrue(p.proof_admitted(d))
  for k,v in [("compile","SUCCESS"),("runtime_backend","UP-TO-DATE"),("r8","UP-TO-DATE"),("closure","MISSING"),("sentry_upload",True),("same_compiler_bytes",False)]:
   b=dict(d);b[k]=v
   with self.assertRaises(ValueError):p.proof_admitted(b)
 def test_exact_program_member(self):
  with tempfile.TemporaryDirectory() as t:
   t=pathlib.Path(t); raw=b"\xca\xfe\xba\xbe1234"
   def jar(name,values):
    f=t/name
    with zipfile.ZipFile(f,"w") as z:
     for k,v in values:z.writestr(k,v)
    return f
   backend=jar("backend.jar",[(p.CLASS,raw)])
   app=jar("app.jar",[(p.CLASS,raw),("Other.class",raw)])
   blank=jar("blank.jar",[("Other.class",raw)])
   stub=jar("stub.jar",[(p.CLASS,b"\xca\xfe\xba\xbebad!")])
   self.assertTrue(p.program_closure([app,blank],backend))
   for roots in [[blank],[app,backend],[stub]]:
    with self.assertRaises(ValueError):p.program_closure(roots,backend)
   directory=t/"classes";target=directory/p.CLASS;target.parent.mkdir(parents=True);target.write_bytes(raw)
   self.assertTrue(p.program_closure([directory],backend))
   target.unlink();target.symlink_to(backend)
   with self.assertRaises(ValueError):p.program_closure([directory],backend)
 def test_bad_jar(self):
  with tempfile.TemporaryDirectory() as t:
   t=pathlib.Path(t);backend=t/"bad.jar"
   with zipfile.ZipFile(backend,"w",compression=zipfile.ZIP_DEFLATED) as z:z.writestr(p.CLASS,b"\xca\xfe\xba\xbe"+b"0"*65536)
   with self.assertRaises(ValueError):p.jar_member(backend,True)
   link=t/"link.jar"; info=zipfile.ZipInfo(p.CLASS);info.create_system=3;info.external_attr=(stat.S_IFLNK|0o777)<<16
   with zipfile.ZipFile(link,"w") as z:z.writestr(info,b"\xca\xfe\xba\xbe1234")
   with self.assertRaises(ValueError):p.jar_member(link,True)
if __name__=="__main__":unittest.main()
