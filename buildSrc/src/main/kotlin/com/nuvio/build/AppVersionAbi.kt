package com.nuvio.build

import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.tools.ToolProvider

data class AppVersion(val name: String, val code: Int)

fun resolveAppVersion(file: File, nameOverride: String?): AppVersion {
    // Preserve the existing first-match xcconfig semantics, including empty values.
    fun value(key: String) = if (!file.exists()) null else file.readLines()
        .asSequence()
        .map(String::trim)
        .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains('=') }
        .map { line ->
            val separatorIndex = line.indexOf('=')
            line.substring(0, separatorIndex).trim() to line.substring(separatorIndex + 1).trim()
        }
        .firstOrNull { (entryKey, _) -> entryKey == key }
        ?.second

    return AppVersion(
        name = nameOverride ?: value("MARKETING_VERSION")
            ?: error("MARKETING_VERSION is missing from ${file.path}"),
        code = value("CURRENT_PROJECT_VERSION")?.toIntOrNull()
            ?: error("CURRENT_PROJECT_VERSION is missing or invalid in ${file.path}"),
    )
}

internal const val APP_VERSION_BACKEND_CLASS = "com/nuvio/app/core/build/abi/AppVersionBackend.class"
private const val APP_VERSION_BACKEND_PACKAGE = "com.nuvio.app.core.build.abi"

internal fun appVersionBackendSource(version: AppVersion?): String {
    val stub = """throw new AssertionError("compile-only AppVersion ABI reached runtime");"""
    val nameBody = version?.let { "return ${it.name.toJavaStringLiteral()};" } ?: stub
    val codeBody = version?.let { "return ${it.code};" } ?: stub
    return """
        |package $APP_VERSION_BACKEND_PACKAGE;
        |public final class AppVersionBackend {
        |    private AppVersionBackend() {}
        |    public static String versionName() { $nameBody }
        |    public static int versionCode() { $codeBody }
        |}
        |""".trimMargin()
}

internal fun writeAppVersionBackendJar(
    version: AppVersion?,
    output: File,
    temporaryDirectory: File,
) {
    // Each invocation owns only its fresh private subtree. No old classes can
    // survive a failed compile and no compiler diagnostics expose source text.
    val work = Files.createTempDirectory(temporaryDirectory.toPath(), "app-version-abi-").toFile()
    try {
        val source = work.resolve("AppVersionBackend.java")
        source.writeText(appVersionBackendSource(version), Charsets.US_ASCII)
        val classes = work.resolve("classes")
        check(classes.mkdir())
        val compiler = checkNotNull(ToolProvider.getSystemJavaCompiler()) {
            "AppVersion ABI requires a JDK compiler"
        }
        val compilerExit = compiler.run(
            null, OutputStream.nullOutputStream(), OutputStream.nullOutputStream(),
            "--release", "11", "-encoding", "US-ASCII", "-proc:none", "-g:none",
            "-d", classes.absolutePath, source.absolutePath,
        )
        check(compilerExit == 0) { "AppVersion ABI backend compilation failed" }
        val inventory = classes.walkTopDown().filter(File::isFile).map {
            it.relativeTo(classes).invariantSeparatorsPath
        }.toList()
        check(inventory == listOf(APP_VERSION_BACKEND_CLASS)) {
            "Unexpected AppVersion ABI class inventory"
        }
        val bytes = classes.resolve(APP_VERSION_BACKEND_CLASS).readBytes()
        check(bytes.size >= 8 && bytes[0] == 0xca.toByte() && bytes[1] == 0xfe.toByte() &&
            bytes[2] == 0xba.toByte() && bytes[3] == 0xbe.toByte() &&
            bytes[6] == 0.toByte() && bytes[7] == 55.toByte()) {
            "Unexpected AppVersion ABI class version"
        }
        val parent = checkNotNull(output.absoluteFile.parentFile)
        check(parent.mkdirs() || parent.isDirectory)
        val pending = Files.createTempFile(parent.toPath(), ".app-version-", ".jar")
        try {
            ZipOutputStream(Files.newOutputStream(pending)).use { zip ->
                val entry = ZipEntry(APP_VERSION_BACKEND_CLASS).apply {
                    method = ZipEntry.STORED
                    size = bytes.size.toLong()
                    compressedSize = size
                    crc = CRC32().apply { update(bytes) }.value
                    // DOS-representable local time gives stable bytes across zones.
                    setTimeLocal(LocalDateTime.of(2000, 1, 1, 0, 0))
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
            Files.move(
                pending, output.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            Files.deleteIfExists(pending)
        }
    } finally {
        work.deleteRecursively()
    }
}

@DisableCachingByDefault(because = "Small deterministic local compile-only ABI stub")
abstract class GenerateAppVersionAbiStub : DefaultTask() {
    @get:Input
    val compilerIdentity: String
        get() = "${System.getProperty("java.vendor")}:${System.getProperty("java.runtime.version")}"

    @get:OutputFile
    abstract val outputJar: RegularFileProperty

    @TaskAction
    fun generate() = writeAppVersionBackendJar(null, outputJar.get().asFile, temporaryDir)
}

@DisableCachingByDefault(because = "Small public-version runtime implementation, local output")
abstract class GenerateAppVersionBackend : DefaultTask() {
    @get:Input
    val compilerIdentity: String
        get() = "${System.getProperty("java.vendor")}:${System.getProperty("java.runtime.version")}"

    @get:Input
    abstract val versionName: Property<String>

    @get:Input
    abstract val versionCode: Property<Int>

    @get:OutputFile
    abstract val outputJar: RegularFileProperty

    @TaskAction
    fun generate() = writeAppVersionBackendJar(
        AppVersion(versionName.get(), versionCode.get()), outputJar.get().asFile, temporaryDir,
    )
}

@DisableCachingByDefault(because = "Small public-version iOS source generation")
abstract class GenerateIosAppVersion : DefaultTask() {
    @get:Input
    abstract val versionName: Property<String>

    @get:Input
    abstract val versionCode: Property<Int>

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun generate() {
        val file = outputFile.get().asFile
        check(file.parentFile.mkdirs() || file.parentFile.isDirectory)
        file.writeText(
            """
            |package com.nuvio.app.core.build
            |
            |actual object AppVersionConfig {
            |    actual val VERSION_NAME: String = ${versionName.get().toKotlinStringLiteral()}
            |    actual val VERSION_CODE: Int = ${versionCode.get()}
            |}
            |""".trimMargin()
        )
    }
}
