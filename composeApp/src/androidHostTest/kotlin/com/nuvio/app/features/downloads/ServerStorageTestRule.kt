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
internal class ServerStorageTestRule : TestRule {
    override fun apply(base: Statement, description: Description): Statement =
        object : Statement() {
            override fun evaluate() {
                val context = RuntimeEnvironment.getApplication()
                val keyBytes = ByteArray(32) { (it + 1).toByte() }
                try {
                    ServerStorage.setHostTestKey(SecretKeySpec(keyBytes, "AES"))
                    ServerStorage.initialize(context)
                    ServerStorage.clear()
                    base.evaluate()
                } finally {
                    ServerStorage.clear()
                    ServerStorage.setHostTestKey(null)
                    Arrays.fill(keyBytes, 0)
                }
            }
        }
}
