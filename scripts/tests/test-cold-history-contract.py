import hashlib,pathlib,tempfile,unittest
import sys
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parents[1]/"ci"))
import cold_history_contract as d
def file(b):return {"kind":"file","bytes":len(b),"sha256":hashlib.sha256(b).hexdigest()}
def record(t):return d.HEADER+t.to_bytes(8,"big")+d.EMPTY_MAP
def declared(t):
 return {"composeApp/build/classes/kotlin/android/main":{"kind":"dir","entries":{"pkg/A.class":file(b"class")} },
         d.CACHEABLE:{"kind":"dir","entries":{d.LAST:file(record(t)),"caches-jvm":{"kind":"dir"},"caches-jvm/table":file(b"state")}}}
class Contract(unittest.TestCase):
 def test_only_exact_timestamp_drift_can_be_classified(self):
  a,b=declared(100),declared(200)
  result=d.cold_result(a,b,True,True,True,True)
  self.assertEqual(result["verdict"],"COLD_SEMANTIC_PARITY_EXPECTED_LAST_BUILD_TIMESTAMP")
  self.assertEqual(result["categories"],{"last_build_record":1})
  self.assertTrue(result["inventory_equal"])
  self.assertEqual(d.cold_result(a,b,True,True,False,True)["verdict"],"HOLD")
  self.assertEqual(d.cold_result(a,b,False,True,True,True)["verdict"],"HOLD")
  self.assertEqual(d.cold_result(a,a,True,True,False,False)["verdict"],"EXACT_COLD_PARITY")
 def test_other_history_or_inventory_or_nonhistory_drift_holds(self):
  a,b=declared(100),declared(200);b[d.CACHEABLE]["entries"]["caches-jvm/table"]=file(b"changed")
  r=d.cold_result(a,b,True,True,True,True);self.assertEqual(r["verdict"],"HOLD");self.assertEqual(r["categories"],{"incremental_cache_tables":1,"last_build_record":1})
  b=declared(200);b[d.CACHEABLE]["entries"]["private_SENTINEL"]=file(b"private")
  r=d.cold_result(a,b,True,True,True,True);self.assertEqual(r["verdict"],"HOLD");self.assertNotIn("private_SENTINEL",str(r));self.assertFalse(r["inventory_equal"])
  b=declared(200);b["composeApp/build/classes/kotlin/android/main"]["entries"]["pkg/A.class"]=file(b"other")
  self.assertEqual(d.cold_result(a,b,True,True,True,True)["verdict"],"HOLD")
 def test_exact_record_shape_timestamp_and_raw_hash(self):
  self.assertTrue(d.exact_empty_map_timestamp(record(150),100,200))
  for raw in (record(150)+b"x",record(150)[:-1]+b"\x01",record(99),b"bad"):
   with self.assertRaises(ValueError):d.exact_empty_map_timestamp(raw,100,200)
  with tempfile.TemporaryDirectory() as temp:
   root=pathlib.Path(temp);p=root/d.CACHEABLE/d.LAST;p.parent.mkdir(parents=True);p.write_bytes(record(150))
   self.assertTrue(d.verify_timestamp_record(root,declared(150),100,200))
   with self.assertRaises(ValueError):d.verify_timestamp_record(root,declared(151),100,200)
   p.unlink();outside=root/"outside";outside.write_bytes(record(150));p.symlink_to(outside)
   with self.assertRaises(ValueError):d.verify_timestamp_record(root,declared(150),100,200)
 def test_bounded_exact_public_timestamp_and_cold(self):
  public=d.DONOR_START_MS+1; a=declared(public); b=declared(d.DONOR_END_MS+1000)
  self.assertTrue(d.verify_public_donor_timestamp(a))
  self.assertTrue(d.verify_cold_history(a,b,record(d.DONOR_END_MS+1000),d.DONOR_END_MS+999,d.DONOR_END_MS+1001))
  with self.assertRaises(ValueError):d.verify_public_donor_timestamp(declared(d.DONOR_START_MS-1))
  with self.assertRaises(ValueError):d.verify_cold_history(a,b,record(d.DONOR_END_MS+1000),d.DONOR_END_MS+1001,d.DONOR_END_MS+1002)
  with self.assertRaises(ValueError):d.verify_cold_history(a,b,record(d.DONOR_END_MS+1001),d.DONOR_END_MS+999,d.DONOR_END_MS+1002)
  b[d.CACHEABLE]["entries"]["caches-jvm/table"]=file(b"other")
  with self.assertRaises(ValueError):d.verify_cold_history(a,b,record(d.DONOR_END_MS+1000),d.DONOR_END_MS+999,d.DONOR_END_MS+1001)
 def test_cold_only_workflow_scope(self):
  root=pathlib.Path(__file__).resolve().parents[2]
  workflow=(root/'.github/workflows/research-stock-cold-history.yml').read_text()
  self.assertIn('test-cold-history-contract.py',workflow);self.assertNotIn('matrix:',workflow)
  self.assertIn('run-id: 53285344156',workflow);self.assertIn('artifact-ids: 18461296317',workflow)
  for forbidden in ('actions/upload-artifact@','actions/cache@','secrets.','pull_request:','workflow_dispatch:'):self.assertNotIn(forbidden,workflow)
 def test_lookups_and_malformed_roots_never_exempt(self):
  a,b=declared(100),declared(200)
  b[d.CACHEABLE]["entries"]["cri/lookups.table"]=file(b"lookup")
  self.assertEqual(d.cold_result(a,b,True,True,True,True)["verdict"],"HOLD")
  a["../other"]={"kind":"absent"}
  with self.assertRaises(ValueError):d.compare_declared(a,b)
if __name__=="__main__":unittest.main()
