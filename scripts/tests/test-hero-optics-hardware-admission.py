# Synthetic tests of the exact hardware-admission parser. No actual APK/device claim.
import unittest
import runpy
from pathlib import Path

admission = runpy.run_path(str(Path(__file__).resolve().parents[1] /
                              "validate-hero-optics-hardware-admission.py"))
validate_manifest = admission["validate_manifest"]
validate_result = admission["validate_result"]
manifest_diagnostics = admission["manifest_diagnostics"]
validate_signer_certificate_rows = admission["validate_signer_certificate_rows"]
validate_signature = admission["validate_signature"]

PACKAGE = "com.nuvio.herooptics.research"
ACTIVITY = "com.nuvio.app.features.home.components.HeroOpticsFixtureActivity"
TEST = "com.nuvio.app.features.home.components.HeroOpticsFixtureTest#firstFrame"
MANIFEST = """<manifest xmlns:android="http://schemas.android.com/apk/res/android"
package="%s"><instrumentation android:name="androidx.test.runner.AndroidJUnitRunner"
android:targetPackage="%s"/><application android:testOnly="true" android:debuggable="true"
android:allowBackup="false" android:hardwareAccelerated="true">
<activity android:name="%s" android:exported="false"/>
</application></manifest>""" % (PACKAGE, PACKAGE, ACTIVITY)

def block(code, identity=TEST):
    klass, method = identity.split("#")
    return "\n".join(("INSTRUMENTATION_STATUS: class=" + klass,
                       "INSTRUMENTATION_STATUS: current=1",
                       "INSTRUMENTATION_STATUS: id=AndroidJUnitRunner",
                       "INSTRUMENTATION_STATUS: numtests=1",
                       "INSTRUMENTATION_STATUS: stream=",
                       "INSTRUMENTATION_STATUS: test=" + method,
                       "INSTRUMENTATION_STATUS_CODE: " + str(code)))

RAW = block(1) + "\n" + block(0) + "\nINSTRUMENTATION_RESULT: stream=\nTime: 0.1\n\nOK (1 test)\n\nINSTRUMENTATION_CODE: -1"

# Actual nonverbose certificate rows captured from the verified v5 SDK37 APK.
# The additional verbose summary and public-key rows below are constructed
# from official Android17 CLI source, not claimed as captured device evidence.
V5_CERT = """V2 Signer: certificate DN: C=US, O=Android, CN=Android Debug
V2 Signer: certificate SHA-256 digest: a88f73d1fc2f93163144b6301ed686376129e389f7ffc9bb25e3de482b381bb9
V2 Signer: certificate SHA-1 digest: 1eb8a2555ebc1210cb1fd9d8914af874f9b10663
V2 Signer: certificate MD5 digest: cc717d1cf34392a16e68e2cf40e61901"""
VERBOSE_PREFIX = """Verifies
Verified using v1 scheme (JAR signing): false
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): false
Verified using v3.1 scheme (APK Signature Scheme v3.1): false
Verified using v3.2 scheme (APK Signature Scheme v3.2): false
Verified using v4 scheme (APK Signature Scheme v4): false
Verified for SourceStamp: false
Number of signers: 1"""
VERBOSE_KEY = "\n".join(("V2 Signer: key algorithm: RSA",
                         "V2 Signer: key size (bits): 2048",
                         "V2 Signer: public key SHA-256 digest: " + "1" * 64,
                         "V2 Signer: public key SHA-1 digest: " + "2" * 40,
                         "V2 Signer: public key MD5 digest: " + "3" * 32))
VERBOSE_SIGNATURE = "\n".join((VERBOSE_PREFIX, V5_CERT, VERBOSE_KEY))

class HardwareAdmissionTests(unittest.TestCase):
    def test_manifest(self):
        self.assertEqual(validate_manifest(MANIFEST, PACKAGE, ACTIVITY)["package"], PACKAGE)
        permission = PACKAGE + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        permitted = MANIFEST.replace("<instrumentation", '<permission android:name="'+permission+'" android:protectionLevel="signature"/><uses-permission android:name="'+permission+'"/><instrumentation', 1)
        self.assertEqual(validate_manifest(permitted, PACKAGE, ACTIVITY)["permissions"], [permission])
        self.assertRaises(ValueError, validate_manifest, permitted.replace("signature", "normal"), PACKAGE, ACTIVITY)

    def test_manifest_denials(self):
        cases = [
            MANIFEST.replace('android:targetPackage="'+PACKAGE+'"', 'android:targetPackage="com.nuvio.media"'),
            MANIFEST.replace('android:testOnly="true"', 'android:testOnly="false"'),
            MANIFEST.replace('android:debuggable="true"', 'android:debuggable="false"'),
            MANIFEST.replace('android:allowBackup="false"', 'android:allowBackup="true"'),
            MANIFEST.replace('android:hardwareAccelerated="true"', 'android:hardwareAccelerated="false"'),
            MANIFEST.replace('android:exported="false"', 'android:exported="true"'),
            MANIFEST.replace('<application ', '<application android:name="com.nuvio.android.NuvioApplication" '),
            MANIFEST.replace('<application ', '<application android:backupAgent=".Agent" '),
            MANIFEST.replace('<instrumentation', '<permission-tree android:name="com.nuvio.research"/><instrumentation', 1),
            MANIFEST.replace('<instrumentation', '<permission-group android:name="com.nuvio.research"/><instrumentation', 1),
            MANIFEST.replace('<instrumentation', '<queries><package android:name="com.nuvio.media"/></queries><instrumentation', 1),
            MANIFEST.replace('<instrumentation', '<uses-permission android:name="android.permission.INTERNET"/><instrumentation', 1),
            MANIFEST.replace('<instrumentation', '<uses-permission-sdk-23 android:name="android.permission.RECORD_AUDIO"/><instrumentation', 1),
            MANIFEST.replace('</application>', '<provider android:name="androidx.startup.InitializationProvider"/></application>'),
            MANIFEST.replace('</application>', '<receiver android:name=".BootReceiver"/></application>'),
            MANIFEST.replace('</application>', '<service android:name=".BackgroundJob"/></application>'),
            MANIFEST.replace('</application>', '<activity android:name=".UnknownActivity" android:exported="false"/></application>'),
            MANIFEST.replace('package="'+PACKAGE+'"', 'android:sharedUserId="com.nuvio.media" package="'+PACKAGE+'"'),
            MANIFEST.replace('package="'+PACKAGE+'"', 'split="config.x86_64" package="'+PACKAGE+'"'),
        ]
        for raw in cases:
            with self.subTest(raw=raw):
                self.assertRaises(ValueError, validate_manifest, raw, PACKAGE, ACTIVITY)

    def test_manifest_shape_diagnostics_do_not_relax_or_leak(self):
        clean = manifest_diagnostics(MANIFEST, PACKAGE, ACTIVITY)
        self.assertEqual(clean["applicationFlags"]["testOnly"], "true")
        self.assertEqual(clean["unknownActivities"], 0)
        self.assertTrue(clean["permissionRequestsAllowed"])
        bad = MANIFEST.replace('android:testOnly="true"', 'android:testOnly="false"').replace(
            'android:allowBackup="false"', 'android:allowBackup="true"').replace(
            '</application>', '<activity android:name=".PRIVATE_VALUE" android:exported="true"/></application>')
        shape = manifest_diagnostics(bad, PACKAGE, ACTIVITY)
        self.assertEqual(shape["applicationFlags"]["testOnly"], "false")
        self.assertEqual(shape["applicationFlags"]["allowBackup"], "true")
        self.assertEqual(shape["unknownActivities"], 1)
        self.assertEqual(shape["exportedOrUnspecifiedActivities"], 1)
        self.assertNotIn("PRIVATE_VALUE", repr(shape))
        self.assertRaises(ValueError, validate_manifest, bad, PACKAGE, ACTIVITY)

    def test_signature_captured_rows_and_verbose_shape(self):
        actual_digest = "a88f73d1fc2f93163144b6301ed686376129e389f7ffc9bb25e3de482b381bb9"
        self.assertEqual(validate_signer_certificate_rows(V5_CERT.splitlines()), actual_digest)
        self.assertEqual(validate_signature(VERBOSE_SIGNATURE)["certificateSha256"], actual_digest)
        self.assertRaises(ValueError, validate_signature, V5_CERT)

    def test_signature_denials(self):
        cases = [
            VERBOSE_SIGNATURE.replace("Number of signers: 1", "Number of signers: 2"),
            VERBOSE_SIGNATURE.replace("V2 Signer:", "V2 Signer #1:"),
            VERBOSE_SIGNATURE.replace("C=US, O=Android, CN=Android Debug", "C=US, O=Android, CN=Android Debug, OU=Extra"),
            VERBOSE_SIGNATURE.replace("CN=Android Debug", "CN=Release"),
            VERBOSE_SIGNATURE.replace("Scheme v2): true", "Scheme v2): false"),
            VERBOSE_SIGNATURE.replace("Scheme v3): false", "Scheme v3): true"),
            VERBOSE_SIGNATURE.replace("Scheme v3.2): false", "Scheme v3.2): true"),
            VERBOSE_SIGNATURE.replace("Verified for SourceStamp: false", "Verified for SourceStamp: true"),
            VERBOSE_SIGNATURE.replace("Verifies\n", ""),
            VERBOSE_SIGNATURE.replace("a88f73d1", "z88f73d1"),
            VERBOSE_SIGNATURE.replace("key size (bits): 2048", "key size (bits): 1024"),
            VERBOSE_SIGNATURE + "\n" + V5_CERT,
            VERBOSE_SIGNATURE + "\nSource Stamp Signer: certificate DN: C=US",
            VERBOSE_SIGNATURE + "\nV3.1 Signer: certificate DN: C=US",
            VERBOSE_SIGNATURE + "\nunknown output",
        ]
        for raw in cases:
            with self.subTest(raw=raw):
                self.assertRaises(ValueError, validate_signature, raw)

    def test_result(self):
        self.assertEqual(validate_result(RAW, [TEST])["passed"], [TEST])

    def test_result_denials(self):
        cases = [
            RAW.replace("STATUS_CODE: 0", "STATUS_CODE: -1"),
            RAW.replace("STATUS_CODE: 0", "STATUS_CODE: -2"),
            RAW.replace("STATUS_CODE: 0", "STATUS_CODE: -3"),
            RAW.replace("STATUS_CODE: 0", "STATUS_CODE: -4"),
            RAW.replace("STATUS_CODE: 0", "STATUS_CODE: 2"),
            RAW.replace("INSTRUMENTATION_CODE: -1", "INSTRUMENTATION_CODE: 0"),
            RAW.replace("OK (1 test)", "OK (0 tests)"),
            RAW.replace("numtests=1", "numtests=0"),
            RAW.replace("test=firstFrame", "test=wrongFrame", 1),
            RAW.replace("current=1", "current=2", 1),
            RAW.replace(block(1) + "\n", "", 1),
            RAW.replace(block(0) + "\n", "", 1),
            RAW.replace(block(1), block(1) + "\n" + block(1), 1),
            RAW + "\nINSTRUMENTATION_ABORTED: process died",
            RAW.replace("INSTRUMENTATION_RESULT: stream=", "INSTRUMENTATION_RESULT: shortMsg=process crashed"),
            RAW.replace("INSTRUMENTATION_CODE: -1", ""),
            RAW.replace("OK (1 test)", "OK (1 test)\nFAILURES!!!"),
            RAW.replace("class=", "class=unexpected\nINSTRUMENTATION_STATUS: class=", 1),
            RAW.replace("class=", "unexpected=1\nINSTRUMENTATION_STATUS: class=", 1),
        ]
        for raw in cases:
            with self.subTest(raw=raw):
                self.assertRaises(ValueError, validate_result, raw, [TEST])

if __name__ == "__main__":
    unittest.main()
