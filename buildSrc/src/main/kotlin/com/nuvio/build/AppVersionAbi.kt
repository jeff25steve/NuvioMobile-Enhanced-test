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
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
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
    writeJavaAbiJar(
        appVersionBackendSource(version), APP_VERSION_BACKEND_CLASS, output, temporaryDirectory,
    )
}

// Both ABI families use one deterministic one-class archive writer.
internal fun writeJavaAbiJar(
    sourceText: String,
    classPath: String,
    output: File,
    temporaryDirectory: File,
    privateRoot: File? = null,
    publicCompileClasspath: List<File> = emptyList(),
) {
    // Only the public selector ABI receives contract classes. The private
    // runtime-config writer must never gain external compiler inputs.
    require(privateRoot == null || publicCompileClasspath.isEmpty())
    require(publicCompileClasspath.all { it.isDirectory || it.isFile })
    privateRoot?.let { preflightPrivateRuntimeBackend(it, output, temporaryDirectory) }
    // Each invocation owns only its fresh private subtree. No old classes can
    // survive a failed compile and no compiler diagnostics expose source text.
    check(sourceText.all { it.code <= 0x7f }) { "Non-ASCII Java ABI source" }
    val work = Files.createTempDirectory(temporaryDirectory.toPath(), "nuvio-abi-").toFile()
    try {
        val source = work.resolve(classPath.substringAfterLast('/').removeSuffix(".class") + ".java")
        privateRoot?.let { requirePrivateOutputPath(it, source) }
        Files.writeString(
            source.toPath(), sourceText, Charsets.US_ASCII,
            StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS,
        )
        val classes = work.resolve("classes")
        check(classes.mkdir())
        val compiler = checkNotNull(ToolProvider.getSystemJavaCompiler()) {
            "Runtime ABI requires a JDK compiler"
        }
        val compilerExit = compiler.run(
            null, OutputStream.nullOutputStream(), OutputStream.nullOutputStream(),
            "--release", "11", "-encoding", "US-ASCII", "-proc:none", "-g:none",
            *if (publicCompileClasspath.isEmpty()) emptyArray() else arrayOf(
                "-classpath", publicCompileClasspath.joinToString(File.pathSeparator) { it.absolutePath },
            ),
            "-d", classes.absolutePath, source.absolutePath,
        )
        check(compilerExit == 0) { "Runtime ABI backend compilation failed" }
        val inventory = classes.walkTopDown().filter(File::isFile).map {
            it.relativeTo(classes).invariantSeparatorsPath
        }.toList()
        check(inventory == listOf(classPath)) {
            "Unexpected runtime ABI class inventory"
        }
        val bytes = classes.resolve(classPath).readBytes()
        check(bytes.size >= 8 && bytes[0] == 0xca.toByte() && bytes[1] == 0xfe.toByte() &&
            bytes[2] == 0xba.toByte() && bytes[3] == 0xbe.toByte() &&
            bytes[6] == 0.toByte() && bytes[7] == 55.toByte()) {
            "Unexpected runtime ABI class version"
        }
        val parent = checkNotNull(output.absoluteFile.parentFile)
        if (privateRoot == null) {
            check(parent.mkdirs() || parent.isDirectory)
        } else {
            requirePrivateOutputPath(privateRoot, parent)
            Files.createDirectories(parent.toPath())
            requirePrivateRegularFileOrAbsent(privateRoot, output)
        }
        val pending = Files.createTempFile(parent.toPath(), ".nuvio-abi-", ".jar")
        try {
            ZipOutputStream(Files.newOutputStream(
                pending, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING,
                LinkOption.NOFOLLOW_LINKS,
            )).use { zip ->
                val entry = ZipEntry(classPath).apply {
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
            privateRoot?.let { requirePrivateRegularFileOrAbsent(it, output) }
            Files.move(
                pending, output.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            Files.deleteIfExists(pending)
        }
    } finally {
        // Files.walk without FOLLOW_LINKS never traverses an unexpected symlink.
        Files.walk(work.toPath()).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { path -> Files.deleteIfExists(path) }
        }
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
