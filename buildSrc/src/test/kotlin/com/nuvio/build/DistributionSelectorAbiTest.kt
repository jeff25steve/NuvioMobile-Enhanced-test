package com.nuvio.build

import java.io.File
import java.lang.reflect.InvocationTargetException
import java.net.URLClassLoader
import java.nio.file.Files
import java.util.zip.ZipFile
import javax.tools.ToolProvider
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DistributionSelectorAbiTest {
    @Test
    fun onlyPublicSelectorIsWrittenAndStubFailsClosed() {
        val root = Files.createTempDirectory("distribution-selector-test").toFile()
        try {
            val classes = root.resolve("classes").apply { mkdir() }
            val contractSource = root.resolve("TrailerPlaybackBackend.java").apply {
                writeText("package com.nuvio.app.features.trailer; public interface TrailerPlaybackBackend {}")
            }
            assertEquals(0, ToolProvider.getSystemJavaCompiler().run(
                null, null, null, "--release", "11", "-d", classes.path, contractSource.path,
            ))
            val first = root.resolve("first/selector.jar")
            val second = root.resolve("second/selector.jar")
            writeDistributionSelectorAbiJar(listOf(classes), first, root)
            writeDistributionSelectorAbiJar(listOf(classes), second, root)
            assertContentEquals(first.readBytes(), second.readBytes())
            ZipFile(first).use { zip ->
                assertEquals(listOf(DISTRIBUTION_SELECTOR_CLASS), zip.entries().asSequence().map { it.name }.toList())
            }
            URLClassLoader(arrayOf(first.toURI().toURL(), classes.toURI().toURL()), null).use { loader ->
                val selector = loader.loadClass("com.nuvio.app.features.trailer.DistributionTrailerSelector")
                val method = selector.getMethod("backend")
                assertEquals("com.nuvio.app.features.trailer.TrailerPlaybackBackend", method.returnType.name)
                val failure = assertFailsWith<InvocationTargetException> { method.invoke(null) }
                assertTrue(failure.cause is AssertionError)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun missingContractCannotProduceASelector() {
        val root = Files.createTempDirectory("distribution-selector-missing").toFile()
        try {
            val output = root.resolve("selector.jar")
            assertFailsWith<IllegalArgumentException> { writeDistributionSelectorAbiJar(emptyList(), output, root) }
            val emptyClasses = root.resolve("empty").apply { mkdir() }
            assertFailsWith<IllegalStateException> {
                writeDistributionSelectorAbiJar(listOf(emptyClasses), output, root)
            }
            assertTrue(!output.exists())
        } finally {
            root.deleteRecursively()
        }
    }
    @Test
    fun privateRuntimeAbiCannotReceivePublicSelectorInputs() {
        val root = Files.createTempDirectory("distribution-selector-private").toFile()
        try {
            val classes = root.resolve("classes").apply { mkdir() }
            val output = root.resolve("private/selector.jar")
            assertFailsWith<IllegalArgumentException> {
                writeJavaAbiJar(
                    "class Invalid {}", DISTRIBUTION_SELECTOR_CLASS, output, root,
                    privateRoot = root, publicCompileClasspath = listOf(classes),
                )
            }
            assertTrue(!output.exists() && root.listFiles()?.toList() == listOf(classes))
        } finally {
            root.deleteRecursively()
        }
    }

}
