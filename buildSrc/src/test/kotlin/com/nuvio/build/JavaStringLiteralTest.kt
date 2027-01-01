package com.nuvio.build

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URLClassLoader
import java.util.Properties
import java.util.Random
import javax.tools.ToolProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class JavaStringLiteralTest {
    @Rule
    @JvmField
    val temporary = TemporaryFolder()

    @Test
    fun escapesAsciiDelimitersAndEveryControlWithoutUnicodeTranslation() {
        assertEquals("\"\\\"\\\\\$\"", "\"\\\$".toJavaStringLiteral())
        assertEquals("\"\\0007\\0370\\1771\"", "\u00007\u001F0\u007F1".toJavaStringLiteral())
        assertEquals("\"\"", "".toJavaStringLiteral())

        val allAsciiWithFollowingDigits = buildString {
            for (code in 0..127) {
                append(code.toChar())
                append('7')
            }
        }
        roundTrip(listOf(allAsciiWithFollowingDigits, "", "\$", "quote: \" apostrophe: '"))
    }

    @Test
    fun unicodeTranslationCannotTurnBackslashTextIntoSyntax() {
        val cases = buildList {
            for (count in 0..8) {
                val slashes = "\\".repeat(count)
                add(slashes + "u000a")
                add(slashes + "uu000d")
                add(slashes + "u0022; throw new AssertionError();")
                add(slashes + "u005c")
                add(slashes + "u0000")
                add(slashes + "\u00E9")
                add(slashes + "\uD83D\uDE00")
                add(slashes + '"')
            }
            add("\\u005cu000a")
            add("\\u005c\\u0022")
            add("\\u0022 + \"not syntax\"")
        }
        roundTrip(cases)
    }

    @Test
    fun allValidUnicodeBoundariesAndDeterministicMixedScalarsRoundTrip() {
        val cases = buildList {
            add("\u0080\u0085\u00FF\u0100\u07FF\u0800\u2028\u2029\uD7FF\uE000\uFEFF\uFFFF")
            add(String(Character.toChars(0x10000)))
            add(String(Character.toChars(0x10FFFF)))
            add("映画 🎬 café")
            val random = Random(0x4E5556494F)
            repeat(128) {
                add(buildString {
                    repeat(random.nextInt(25)) {
                        var point: Int
                        do {
                            point = random.nextInt(0x110000)
                        } while (point in 0xD800..0xDFFF)
                        append(String(Character.toChars(point)))
                    }
                })
            }
        }
        roundTrip(cases)
    }

    @Test
    fun decodedJavaPropertiesValuesKeepExactWhitespaceAndEscapes() {
        val raw = """
            latin=café
            controls=one\t\n\r\f\u0000\u001F\u007Ftwo
            supplementary=\uD83D\uDE00
            escaped=\\u000a\\u0022\\u005c
            leading=\ leading
            continued=left\
                right
            empty=
            duplicate=older
            duplicate=newer
        """.trimIndent()
        val props = Properties().apply {
            load(ByteArrayInputStream(raw.toByteArray(Charsets.ISO_8859_1)))
        }
        val expected = listOf(
            "café", "one\t\n\r\u000C\u0000\u001F\u007Ftwo", "\uD83D\uDE00",
            "\\u000a\\u0022\\u005c", " leading", "leftright", "", "newer",
        )
        val actual = listOf(
            "latin", "controls", "supplementary", "escaped", "leading",
            "continued", "empty", "duplicate",
        ).map(props::getProperty)
        assertEquals(expected, actual)
        roundTrip(actual)
    }

    @Test
    fun rejectsMalformedUtf16WithoutPrintingConfigurationValues() {
        val high = 0xD800.toChar()
        val low = 0xDC00.toChar()
        for (value in listOf(
            "sentinel$high", "sentinel$low", "sentinel$high$high$low",
            "sentinel$low$high", "sentinel${high}x",
        )) {
            assertRejected(value, "Runtime configuration string contains malformed UTF-16.")
        }
        val props = Properties().apply {
            load(ByteArrayInputStream("bad=\\uD800".toByteArray(Charsets.US_ASCII)))
        }
        assertRejected(props.getProperty("bad"), "Runtime configuration string contains malformed UTF-16.")
    }

    @Test
    fun enforcesJavacAndModifiedUtf8ConstantLimitsWithoutLeakingValues() {
        val message = "Runtime configuration string exceeds Java string constant capacity."
        assertRejected("a".repeat(65_535), message)
        assertRejected("\u0000".repeat(32_768), message)
        assertRejected("\u0800".repeat(21_846), message)
        assertRejected("\uD83D\uDE00".repeat(10_923), message)

        // char-count limit and modified UTF-8 byte limit differ. These cases
        // exercise legal maxima against the actual pinned JDK compiler.
        roundTrip(listOf(
            "a".repeat(65_534),
            "\u0000".repeat(32_767) + "a",
            "\u0800".repeat(21_845),
        ))
    }

    private fun assertRejected(value: String, expectedMessage: String) {
        try {
            value.toJavaStringLiteral()
            fail("Invalid configuration was accepted.")
        } catch (error: IllegalArgumentException) {
            assertEquals(expectedMessage, error.message)
        }
    }

    /** Test oracle uses the actual javac source translator and Java class reader. */
    private fun roundTrip(values: List<String>) {
        val directory = temporary.newFolder()
        val literals = values.map { value ->
            value.toJavaStringLiteral().also { literal ->
                assertTrue("Generated source must be ASCII and one line.", literal.all { it.code in 0x20..0x7E })
            }
        }
        val source = directory.resolve("JavaLiteralOracle.java")
        source.writeText(
            "public final class JavaLiteralOracle { " +
                "public static String[] values() { return new String[] {" +
                literals.joinToString(",") + "}; } }",
            Charsets.US_ASCII,
        )

        val compiler = checkNotNull(ToolProvider.getSystemJavaCompiler()) {
            "The actual JDK compiler is required for Java backend qualification."
        }
        val diagnostics = ByteArrayOutputStream()
        val result = compiler.run(
            null, diagnostics, diagnostics,
            "--release", "11", "-encoding", "US-ASCII", "-proc:none",
            "-d", directory.absolutePath, source.absolutePath,
        )
        // Source and values are exclusively synthetic, but even on compiler
        // failure the test emits only a categorical error and exit status.
        assertEquals("Generated Java literal failed to compile.", 0, result)

        URLClassLoader(arrayOf(directory.toURI().toURL()), null).use { loader ->
            val oracle = Class.forName("JavaLiteralOracle", true, loader)
            val actual = oracle.getMethod("values").invoke(null) as Array<*>
            assertEquals(values.size, actual.size)
            for (index in values.indices) {
                assertTrue("Decoded Java literal differs at case $index.", values[index] == actual[index])
            }
        }
    }
}
