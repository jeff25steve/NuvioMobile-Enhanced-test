package com.nuvio.build

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.lang.reflect.InvocationTargetException
import java.net.URLClassLoader
import java.util.zip.ZipFile

class DistributionPolicyAbiTest {
    @get:Rule val temporary = TemporaryFolder()

    private val allBoolean = setOf(
        "pluginsEnabled", "supportersContributorsPageEnabled", "donationActionsEnabled",
        "donationProgressEnabled", "accountDeletionEnabled", "personalMediaAddonCopyEnabled",
        "p2pEnabled", "usenetEnabled", "youTubeTrailerPlaybackEnabled", "heroTrailerPlaybackSupported",
        "inAppUpdaterEnabled", "imdbRatingLogoEnabled", "mediaPlaybackForegroundServiceEnabled",
        "downloadForegroundServiceEnabled", "customServerConnectionsEnabled",
    )
    private val fullEnabled = allBoolean - setOf(
        "donationProgressEnabled", "accountDeletionEnabled", "personalMediaAddonCopyEnabled",
    )
    private val storeEnabled = setOf(
        "supportersContributorsPageEnabled", "donationProgressEnabled", "accountDeletionEnabled",
        "p2pEnabled", "usenetEnabled", "heroTrailerPlaybackSupported",
    )

    @Test
    fun exactPolicyRolesShareOneAbiAndKeepLegacyValues() {
        val root = temporary.newFolder()
        fun jar(role: String, label: String) = root.resolve("$label.jar").also {
            writeDistributionPolicyBackendJar(role, it, root)
            ZipFile(it).use { zip ->
                assertEquals(listOf(DISTRIBUTION_POLICY_BACKEND_CLASS), zip.entries().toList().map { entry -> entry.name })
            }
        }
        val jars = listOf("stub", "full", "playstore").associateWith { jar(it, it) }
        for ((role, file) in jars) {
            assertArrayEquals(file.readBytes(), jar(role, "$role-repeat").readBytes())
            URLClassLoader(arrayOf(file.toURI().toURL()), null).use { loader ->
                val type = loader.loadClass("com.nuvio.app.core.build.abi.DistributionPolicyBackend")
                assertEquals(allBoolean + "trailerPlaybackMode", type.declaredMethods.map { it.name }.toSet())
                assertEquals(16, type.declaredMethods.size)
                for (method in type.declaredMethods) {
                    assertTrue(java.lang.reflect.Modifier.isStatic(method.modifiers))
                    assertTrue(java.lang.reflect.Modifier.isPublic(method.modifiers))
                    assertEquals(0, method.parameterCount)
                    assertEquals(
                        if (method.name == "trailerPlaybackMode") String::class.java else Boolean::class.javaPrimitiveType,
                        method.returnType,
                    )
                    if (role == "stub") {
                        val failure = assertThrows(InvocationTargetException::class.java) { method.invoke(null) }
                        assertTrue(failure.cause is AssertionError)
                    } else {
                        val expected = if (method.name == "trailerPlaybackMode") "IN_APP"
                        else method.name in if (role == "full") fullEnabled else storeEnabled
                        assertEquals(expected, method.invoke(null))
                    }
                }
            }
        }
        assertFalse(jars.getValue("full").readBytes().contentEquals(jars.getValue("playstore").readBytes()))
        assertFalse(jars.getValue("stub").readBytes().contentEquals(jars.getValue("full").readBytes()))
    }

    @Test
    fun sourceAndPackageRoleMustAgreeUntilNeutralCoreCutCompletes() {
        for (role in listOf("full", "playstore")) {
            validatePolicyPackageDistribution(emptySet(), role)
            validatePolicyPackageDistribution(setOf(role), role)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validatePolicyPackageDistribution(setOf("full"), "playstore")
        }
        assertThrows(IllegalArgumentException::class.java) {
            validatePolicyPackageDistribution(setOf("playstore"), "full")
        }
        assertThrows(IllegalArgumentException::class.java) {
            validatePolicyPackageDistribution(setOf("full", "playstore"), "full")
        }
        assertThrows(IllegalArgumentException::class.java) {
            validatePolicyPackageDistribution(emptySet(), "unknown")
        }
    }

    @Test
    fun aggregateAndAliasSelectOnlyActualMatchingVariant() {
        val variants = listOf(
            listOf("distribution" to "full"),
            listOf("distribution" to "playstore"),
            listOf("region" to "eu", "distribution" to "full"),
        )
        for (task in listOf(":androidApp:assemble", ":baselineProfile:assemble", ":customAlias")) {
            for (role in listOf("full", "playstore")) {
                val selected = resolvePolicySourceDistribution(role, listOf(task))
                assertEquals(role, selected)
                for (variant in variants) {
                    assertEquals(variant.single { it.first == "distribution" }.second == role,
                        policyVariantEnabled(selected, variant))
                }
            }
        }
        assertEquals("playstore", resolvePolicySourceDistribution(null, listOf(":customAlias")))
        assertEquals("full", resolvePolicySourceDistribution(null, listOf(":androidApp:assembleFullDebug")))
        assertEquals("playstore", resolvePolicySourceDistribution(null, listOf(":baselineProfile:assemblePlaystoreBenchmarkRelease")))
        assertThrows(IllegalArgumentException::class.java) {
            resolvePolicySourceDistribution(null, listOf(":androidApp:assemble"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            resolvePolicySourceDistribution("playstore", listOf(":androidApp:assembleFullDebug"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            policyVariantEnabled("full", emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            policyVariantEnabled("full", listOf("distribution" to "unexpected"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            policyVariantEnabled("full", listOf("distribution" to "full", "distribution" to "playstore"))
        }
    }

    @Test
    fun unknownRoleFailsBeforeCreatingOutput() {
        val root = temporary.newFolder()
        val out = root.resolve("unknown.jar")
        assertThrows(IllegalArgumentException::class.java) { writeDistributionPolicyBackendJar("unknown", out, root) }
        assertFalse(out.exists())
    }
}
