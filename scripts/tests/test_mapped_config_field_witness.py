import os
import pathlib
import tempfile
import unittest
import mapped_config_field_witness as s
import mapped_dex_witness as w
ARGS=w.STRING+w.STRING
FIELDS={"backendUrl":"url","publishableKey":"key"}
GOOD=""".method public constructor <init>(Ljava/lang/String;Ljava/lang/String;)V
    .registers 3
    invoke-direct {p0}, Ljava/lang/Object;-><init>()V
    iput-object p1, p0, Lwitness/P;->url:Ljava/lang/String;
    iput-object p2, p0, Lwitness/P;->key:Ljava/lang/String;
    return-void
.end method
"""
MAPPING=w.CONFIG+" -> witness.P:\n    java.lang.String backendUrl -> url\n    java.lang.String publishableKey -> key\n"+w.OWNER+" -> witness.A:\n    "+w.CONFIG+" officialConfiguration() -> a\n"
class Tests(unittest.TestCase):
    def test_exact_field_role(self):
        self.assertTrue(s.prove_constructor(GOOD,"witness.P",ARGS,FIELDS))
        self.assertTrue(s.prove_constructor(GOOD.replace(".registers 3",".locals 0").replace("p0","v0").replace("p1","v1").replace("p2","v2"),"witness.P",ARGS,FIELDS))
        self.assertTrue(s.prove_constructor(GOOD.replace(".registers 3",".registers 4").replace("iput-object p1","move-object v0, p1\n    iput-object v0"),"witness.P",ARGS,FIELDS))
    def test_wrong_role_and_unsupported_rejected(self):
        for code in (GOOD.replace("p1, p0","p2, p0"),GOOD.replace("p2, p0","p1, p0"),GOOD.replace("return-void","iput-object p2, p0, Lwitness/P;->url:Ljava/lang/String;\n    return-void"),GOOD.replace("return-void","invoke-static {p0}, Lother/X;->mutate(Lwitness/P;)V\n    return-void"),GOOD.replace("return-void","goto :end\n    return-void"),GOOD.replace("iput-object p1","const/4 v1, 0x0\n    iput-object p1"),GOOD.replace("Ljava/lang/Object;-><init>","Lother/X;-><init>"),GOOD.replace("return-void","iput-object p0, p0, Lwitness/P;->other:Lwitness/P;\n    return-void")):
            with self.assertRaises(ValueError):s.prove_constructor(code,"witness.P",ARGS,FIELDS)
        with self.assertRaises(ValueError):s.prove_constructor(GOOD,"witness.P",ARGS,{"backendUrl":"key","publishableKey":"url"})
    def test_exact_mapping_field_authority(self):
        with tempfile.TemporaryDirectory() as t:
            p=pathlib.Path(t)/"mapping.txt"
            p.write_text(MAPPING);self.assertEqual(s.mapped_fields(p,"witness.P"),FIELDS)
            for bad in (MAPPING.replace("publishableKey -> key","publishableKey -> url"),MAPPING.replace("    java.lang.String publishableKey -> key\n",""),MAPPING.replace("    java.lang.String publishableKey -> key\n","    java.lang.String publishableKey -> key\n    java.lang.String publishableKey -> k2\n")):
                p.write_text(bad)
                with self.assertRaises(ValueError):s.mapped_fields(p,"witness.P")
    def test_real_d8_synthetic_no_secret(self):
        if not os.getenv("SYNTHETIC_D8_APK"):self.skipTest("explicit fixture unavailable")
        env={k:os.environ[k] for k in ("PATH","HOME","JAVA_HOME","LANG") if k in os.environ}
        with tempfile.TemporaryDirectory() as t:
            p=pathlib.Path(t)/"mapping.txt";p.write_text(MAPPING)
            self.assertTrue(s.verify(os.environ["APK_ANALYZER"],os.environ["SYNTHETIC_D8_APK"],p,"a",env))
            with self.assertRaises(ValueError):s.verify(os.environ["APK_ANALYZER"],os.environ["SYNTHETIC_D8_APK"],p,"b",env)
            p.write_text(MAPPING.replace("backendUrl -> url","backendUrl -> key").replace("publishableKey -> key","publishableKey -> url"))
            with self.assertRaises(ValueError):s.verify(os.environ["APK_ANALYZER"],os.environ["SYNTHETIC_D8_APK"],p,"a",env)
if __name__=="__main__":unittest.main()
