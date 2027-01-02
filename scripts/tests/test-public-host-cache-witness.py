#!/usr/bin/env python3
import importlib.util, io, json, os, tarfile, tempfile, unittest
from pathlib import Path
p=Path(__file__).parents[1]/"ci/public-host-cache-witness.py"
spec=importlib.util.spec_from_file_location("witness",p)
w=importlib.util.module_from_spec(spec);spec.loader.exec_module(w)
TASK=":compileAndroidMain"
KEY="a"*32

class WitnessTest(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.root=Path(self.temp.name).resolve()
        self.cache=self.root/"cache";self.cache.mkdir()
        self.project=self.root/"project"
        self.a=self.project/"build/a";self.a.mkdir(parents=True)
        self.b=self.project/"build/b";self.b.mkdir()
        (self.a/"a.class").write_bytes(b"abc")
        (self.b/"state.bin").write_bytes(b"def")
        self.log=self.root/"log"
        self.log.write_text(f"Build cache key for task '{TASK}' is {KEY}\nStored cache entry for task '{TASK}' with cache key {KEY}\n"+w.PREFIX+'["build/a","build/b"]\n')
        self.rows=[
            ("METADATA",self.origin(),tarfile.REGTYPE),
            ("tree-first",b"",tarfile.DIRTYPE),
            ("tree-first/a.class",b"abc",tarfile.REGTYPE),
            ("tree-second",b"",tarfile.DIRTYPE),
            ("tree-second/state.bin",b"def",tarfile.REGTYPE)]
    def tearDown(self): self.temp.cleanup()
    def origin(self):
        return ("#Generated origin information\n#Sat Jan 02 11:29:06 GMT 2027\n"
            f"buildCacheKey={KEY}\nbuildInvocationId=mfccitjkojfyxevu7pfwu5tgka\n"
            "creationTime=1798889346590\nexecutionTime=257\ngradleVersion=9.9.4\n"
            "identity=\\:compileAndroidMain\ntype=org.gradle.api.internal.tasks.execution.TaskExecution\n").encode()
    def pack(self,rows=None):
        # Build a single gzip without embedded filename (actual Gradle header shape).
        import gzip
        with (self.cache/KEY).open("wb") as target,gzip.GzipFile(fileobj=target,mode="wb",filename="") as gz,tarfile.open(fileobj=gz,mode="w|") as ar:
            for name,data,kind in (self.rows if rows is None else rows):
                e=tarfile.TarInfo(name);e.type=kind;e.size=len(data)
                if kind==tarfile.SYMTYPE:e.linkname="elsewhere"
                ar.addfile(e,io.BytesIO(data))
    def audit(self):return w.audit(self.project,self.cache,self.log,TASK,"build")
    def test_exact(self):
        self.pack();r=self.audit();self.assertEqual(r["properties"],{"first":"build/a","second":"build/b"})
    def test_duplicate_or_nonfresh_log(self):
        self.pack()
        self.log.write_text(self.log.read_text()*2)
        with self.assertRaises(ValueError):self.audit()
        self.log.write_text(f"Build cache key for task '{TASK}' is {KEY}\n"+w.PREFIX+'["build/a","build/b"]\n')
        with self.assertRaises(ValueError):self.audit()
    def test_wrong_bytes_unknown_property_duplicate_member(self):
        for rows in (self.rows[:2]+[("tree-first/a.class",b"bad",tarfile.REGTYPE)]+self.rows[3:],
                     self.rows+[("tree-third",b"",tarfile.DIRTYPE)],self.rows+[self.rows[-1]]):
            self.pack(rows)
            with self.assertRaises(ValueError):self.audit()
    def test_link_traversal_and_origin(self):
        for rows in (self.rows+[("tree-first/link",b"",tarfile.SYMTYPE)],
                     self.rows+[("tree-first/../private",b"x",tarfile.REGTYPE)],
                     [("METADATA",self.origin()+b"secret=wrong\n",tarfile.REGTYPE)]+self.rows[1:]):
            self.pack(rows)
            with self.assertRaises(ValueError):self.audit()
    def test_tar_trailer_and_linked_key(self):
        self.pack()
        with (self.cache/KEY).open("ab") as f:f.write(b"trailing")
        with self.assertRaises(ValueError):self.audit()
        self.pack()
        k=self.cache/KEY; alt=self.cache/"other";k.rename(alt);k.symlink_to(alt)
        with self.assertRaises(ValueError):self.audit()
    def test_ambiguous_mapping_and_linked_root(self):
        (self.b/"state.bin").unlink();(self.b/"a.class").write_bytes(b"abc")
        rows=self.rows[:-1]+[("tree-second/a.class",b"abc",tarfile.REGTYPE)]
        self.pack(rows)
        with self.assertRaises(ValueError):self.audit()
        (self.b/"a.class").unlink();self.b.rmdir();self.b.symlink_to(self.a,target_is_directory=True)
        with self.assertRaises(ValueError):self.audit()
    def test_gradle_escaped_property_canonical_roundtrip(self):
        rows=[(name.replace("tree-first","tree-first%24kotlin_gradle_plugin_common"),data,kind) for name,data,kind in self.rows]
        self.pack(rows)
        self.assertEqual(self.audit()["properties"]["first$kotlin_gradle_plugin_common"],"build/a")
        for bad in ("first%2524kotlin_gradle_plugin_common","first%2Fescape","first%2E","first$raw","first+space","first%ZZ","%FF","%2E%2E"):
            rows=[(name.replace("tree-first","tree-"+bad),data,kind) for name,data,kind in self.rows]
            self.pack(rows)
            with self.assertRaises(ValueError):self.audit()
    def test_unknown_gzip_header(self):
        self.pack();k=self.cache/KEY;raw=bytearray(k.read_bytes());raw[3]=8;k.write_bytes(raw)
        with self.assertRaises(ValueError):self.audit()
if __name__=="__main__":unittest.main()
