package com.nuvio.app.features.downloads

import com.nuvio.app.features.servers.ServerStorage
import java.util.Arrays
import javax.crypto.spec.SecretKeySpec
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.robolectric.RuntimeEnvironment

/**
 * Supplies a deterministic software AES key only to Robolectric host tests.
 * Production code continues to use AndroidKeyStore-backed keys.
 */
class ServerStorageTestRule : TestRule {
    override fun apply(base: Statement, description: Description): Statement =
        object : Statement() {
            override fun evaluate() {
                val context = RuntimeEnvironment.getApplication()
                val keyBytes = ByteArray(32) { (it + 1).toByte() }
                try {
                    ServerStorage.setHostTestKey(SecretKeySpec(keyBytes, "AES"))
                    ServerStorage.initialize(context)
                    // Keep the same host-only key for the whole test process. Gradle may run
                    // test classes in parallel; per-test cleanup here would invalidate another
                    // class's encrypted transfer record or remove its SharedPreferences entry.
                    base.evaluate()
                } finally {
                    Arrays.fill(keyBytes, 0)
                }
            }
        }
}
