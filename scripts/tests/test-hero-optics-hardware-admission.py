# Synthetic tests of the exact hardware-admission parser. No actual APK/device claim.
import unittest
import runpy
from pathlib import Path

admission = runpy.run_path(str(Path(__file__).resolve().parents[1] /
                              "validate-hero-optics-hardware-admission.py"))
validate_manifest = admission["validate_manifest"]
validate_result = admission["validate_result"]
manifest_diagnostics = admission["manifest_diagnostics"]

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
