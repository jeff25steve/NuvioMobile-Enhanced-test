package com.nuvio.build

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.lang.reflect.InvocationTargetException
import java.net.URLClassLoader
import java.util.zip.ZipFile

class AppVersionAbiTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun versionResolutionPreservesFirstMatchDefaultsAndExplicitOverride() {
        val config = temporary.newFile()
        config.writeText(
            "# MARKETING_VERSION=comment\n  MARKETING_VERSION = 1.1.0-beta.9  \n" +
                "MARKETING_VERSION=ignored\nCURRENT_PROJECT_VERSION=167\nCURRENT_PROJECT_VERSION=168\n"
        )
        assertEquals(AppVersion("1.1.0-beta.9", 167), resolveAppVersion(config, null))
        assertEquals(AppVersion("1.1.0-abi.fixture", 167), resolveAppVersion(config, "1.1.0-abi.fixture"))
        assertEquals(AppVersion("", 167), resolveAppVersion(config, ""))
        assertEquals(AppVersion("  raw  ", 167), resolveAppVersion(config, "  raw  "))
        config.writeText("CURRENT_PROJECT_VERSION=168\n")
        assertEquals(AppVersion("override", 168), resolveAppVersion(config, "override"))
        assertThrows(IllegalStateException::class.java) { resolveAppVersion(config, null) }
        config.writeText("MARKETING_VERSION=ok\nCURRENT_PROJECT_VERSION=not-an-int\n")
        assertThrows(IllegalStateException::class.java) { resolveAppVersion(config, null) }
        config.writeText("MARKETING_VERSION=ok\n")
        assertThrows(IllegalStateException::class.java) { resolveAppVersion(config, null) }
    }

    @Test
    fun exactBackendRolesHaveIdenticalApiAndDeterministicBytes() {
        val root = temporary.newFolder()
        fun jar(label: String, version: AppVersion?) = root.resolve("$label.jar").also {
            writeAppVersionBackendJar(version, it, root)
            ZipFile(it).use { zip ->
                assertEquals(listOf(APP_VERSION_BACKEND_CLASS), zip.entries().toList().map { entry -> entry.name })
            }
        }
        val value = AppVersion("v\"\\\$é😀\n\u0000", Int.MIN_VALUE)
        val stub = jar("stub", null)
        val runtime = jar("runtime", value)
        assertArrayEquals(stub.readBytes(), jar("stub-repeat", null).readBytes())
        assertArrayEquals(runtime.readBytes(), jar("runtime-repeat", value).readBytes())
        assertFalse(stub.readBytes().contentEquals(runtime.readBytes()))
        fun load(file: java.io.File, check: (Class<*>) -> Unit) {
            URLClassLoader(arrayOf(file.toURI().toURL()), null).use { loader ->
                val type = loader.loadClass("com.nuvio.app.core.build.abi.AppVersionBackend")
                assertEquals(String::class.java, type.getMethod("versionName").returnType)
                assertEquals(Int::class.javaPrimitiveType, type.getMethod("versionCode").returnType)
                check(type)
            }
        }
        load(stub) { type ->
            for (name in listOf("versionName", "versionCode")) {
                val failure = assertThrows(InvocationTargetException::class.java) {
                    type.getMethod(name).invoke(null)
                }
                assertTrue(failure.cause is AssertionError)
            }
        }
        load(runtime) { type ->
            assertEquals(value.name, type.getMethod("versionName").invoke(null))
            assertEquals(value.code, type.getMethod("versionCode").invoke(null))
        }
        load(jar("blank", AppVersion("", 167))) { type ->
            assertEquals("", type.getMethod("versionName").invoke(null))
            assertEquals(167, type.getMethod("versionCode").invoke(null))
        }
    }
}
