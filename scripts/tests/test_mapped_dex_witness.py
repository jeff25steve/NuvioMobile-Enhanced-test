import os,pathlib,tempfile,unittest
import mapped_dex_witness as w
BASE=''' .registers 3
new-instance v0, Lwitness/P;
const-string v1, "https://stage-a.example.invalid"
const-string v2, "synthetic-stage-a-nonsecret"
invoke-direct {v0, v1, v2}, Lwitness/P;-><init>(Ljava/lang/String;Ljava/lang/String;)V
return-object v0'''
def code(body):return '.class public final Lwitness/A;\n.method public static a()Lwitness/P;\n'+body+'\n.end method\n'
class Contract(unittest.TestCase):
 def test_direct_dataflow_and_same_return(self):
  self.assertTrue(w.prove_method(code(BASE),'witness.A','a','witness.P','a'))
  for b in (BASE.replace('v1, v2','v2, v1'),BASE.replace('return-object v0','return-object v2'),BASE.replace('invoke-direct','invoke-static'),BASE.replace('return-object v0','goto :end\nreturn-object v0'),BASE.replace('return-object v0','const/4 v0, 0x0\nreturn-object v0'),BASE.replace('const-string v2','const-wide v0, 0x0\nconst-string v2')):
   with self.assertRaises(ValueError):w.prove_method(code(b),'witness.A','a','witness.P','a')
  with self.assertRaises(ValueError):w.prove_method(code(BASE),'witness.A','a','witness.P','b')
 def test_range_registers_and_moves(self):
  b=BASE.replace('invoke-direct {v0, v1, v2}','invoke-direct/range {v0 .. v2}').replace('return-object v0','move-object v2, v0\nreturn-object v2')
  self.assertTrue(w.prove_method(code(b),'witness.A','a','witness.P','a'))
  self.assertEqual(w.argument_width('Ljava/lang/String;[JJD'),6)
 def test_exact_mapping_and_qualified_inline_candidate(self):
  with tempfile.TemporaryDirectory() as d:
   p=pathlib.Path(d)/'mapping.txt';p.write_text(w.CONFIG+' -> witness.P:\n'+w.OWNER+' -> witness.A:\n    1:4:'+w.CONFIG+' officialConfiguration():3:6 -> a\nother.Owner -> witness.B:\n    2:5:'+w.CONFIG+' '+w.OWNER+'.officialConfiguration():3:6 -> b\n')
   self.assertEqual(w.mapping_candidates(p),('witness.P',[('witness.A','a'),('witness.B','b')]))
   p.write_text(w.CONFIG+' -> witness.P:\nother.Owner -> witness.A:\n    '+w.CONFIG+' officialConfiguration() -> a\n')
   with self.assertRaises(ValueError):w.mapping_candidates(p)
if __name__=='__main__':unittest.main()
