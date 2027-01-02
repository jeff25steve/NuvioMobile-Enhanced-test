package com.nuvio.build

import org.gradle.api.DefaultTask
import org.gradle.api.configuration.BuildFeatures
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.Properties
import javax.inject.Inject

internal data class RuntimeField(
    val packageName: String,
    val objectName: String,
    val name: String,
    val key: String,
    val fallback: String,
    val trimmedEnvironmentFallback: Boolean = false,
) {
    val method: String get() = "get${objectName}_$name"
}

internal val runtimeFields = listOf(
    RuntimeField("com.nuvio.app.core.network", "SupabaseConfig", "URL", "NUVIO_SUPABASE_URL", "", true),
    RuntimeField("com.nuvio.app.core.network", "SupabaseConfig", "ANON_KEY", "NUVIO_SUPABASE_ANON_KEY", "", true),
    RuntimeField("com.nuvio.app.core.network", "SupabaseConfig", "FALLBACK_URL", "NUVIO_SUPABASE_FALLBACK_URL", "", true),
    RuntimeField("com.nuvio.app.core.diagnostics", "SentryConfig", "DSN", "SENTRY_DSN", "", true),
    RuntimeField("com.nuvio.app.features.tmdb", "TmdbConfig", "API_KEY", "TMDB_API_KEY", "", true),
    RuntimeField("com.nuvio.app.features.trakt", "TraktConfig", "CLIENT_ID", "TRAKT_CLIENT_ID", ""),
    RuntimeField("com.nuvio.app.features.trakt", "TraktConfig", "REDIRECT_URI", "TRAKT_REDIRECT_URI", "nuvio://auth/trakt"),
    RuntimeField("com.nuvio.app.features.simkl", "SimklConfig", "CLIENT_ID", "SIMKL_CLIENT_ID", ""),
    RuntimeField("com.nuvio.app.features.simkl", "SimklConfig", "REDIRECT_URI", "SIMKL_REDIRECT_URI", "nuvio://auth/simkl"),
    RuntimeField("com.nuvio.app.features.simkl", "SimklConfig", "APP_NAME", "SIMKL_APP_NAME", "nuvio"),
    RuntimeField("com.nuvio.app.features.mdblist", "MdbListConfig", "CLIENT_ID", "MDBLIST_CLIENT_ID", ""),
    RuntimeField("com.nuvio.app.features.player.skip", "IntroDbConfig", "URL", "INTRODB_API_URL", ""),
    RuntimeField("com.nuvio.app.features.details", "ImdbEpisodeRatingsConfig", "IMDB_RATINGS_API_BASE_URL", "IMDB_RATINGS_API_BASE_URL", ""),
    RuntimeField("com.nuvio.app.features.details", "ImdbEpisodeRatingsConfig", "IMDB_TAPFRAME_API_BASE_URL", "IMDB_TAPFRAME_API_BASE_URL", ""),
    RuntimeField("com.nuvio.app.features.details", "ImdbEpisodeRatingsConfig", "OMDB_API_KEY", "OMDB_API_KEY", ""),
    RuntimeField("com.nuvio.app.features.debrid", "PremiumizeConfig", "CLIENT_ID", "PREMIUMIZE_CLIENT_ID", ""),
    RuntimeField("com.nuvio.app.features.settings", "CommunityConfig", "CONTRIBUTIONS_URL", "CONTRIBUTIONS_URL", ""),
    RuntimeField("com.nuvio.app.features.settings", "CommunityConfig", "SUPPORTERS_WALL_URL", "SUPPORTERS_WALL_URL", "https://nuvio.tv/api/supporters/wall"),
    RuntimeField("com.nuvio.app.features.settings", "CommunityConfig", "DONATIONS_BASE_URL", "DONATIONS_BASE_URL", ""),
    RuntimeField("com.nuvio.app.features.settings", "CommunityConfig", "DONATIONS_DONATE_URL", "DONATIONS_DONATE_URL", ""),
).also { fields ->
    check(fields.size == 20 && fields.map { it.key }.distinct().size == 20 &&
        fields.map { it.method }.distinct().size == 20)
}

internal const val RUNTIME_BACKEND_CLASS = "com/nuvio/app/core/build/abi/RuntimeConfigBackend.class"

internal fun resolveRuntimeConfig(
    props: Properties,
    environment: (String) -> String?,
): Map<RuntimeField, String> = runtimeFields.associateWith { field ->
    if (field.trimmedEnvironmentFallback) {
        props.getProperty(field.key)?.trim()?.takeIf { it.isNotBlank() }
            ?: environment(field.key)?.trim()?.takeIf { it.isNotBlank() }
            ?: field.fallback
    } else {
        // The legacy generator deliberately preserves raw decoded local-only
        // values, including explicit empties and surrounding whitespace.
        props.getProperty(field.key, field.fallback)
    }
}

internal fun runtimeBackendSource(values: Map<RuntimeField, String>?): String {
    check(values == null || values.keys == runtimeFields.toSet()) { "Invalid runtime ABI field inventory" }
    val methods = runtimeFields.joinToString("\n") { field ->
        val body = if (values == null) {
            """throw new AssertionError("compile-only runtime ABI reached runtime");"""
        } else {
            "return ${values.getValue(field).toJavaStringLiteral()};"
        }
        "    public static String ${field.method}() { $body }"
    }
    return """
        |package com.nuvio.app.core.build.abi;
        |public final class RuntimeConfigBackend {
        |    private RuntimeConfigBackend() {}
        |$methods
        |}
        |""".trimMargin()
}

private val publicNativeRuntimePhases = setOf("public-native-prime", "public-native-arm64")
private val runtimePhases = setOf("local", "private", "host-synthetic", "producer", "private-selector") +
    publicNativeRuntimePhases
private val isolatedRuntimePhases = setOf("private", "private-selector", "producer") + publicNativeRuntimePhases

fun isPublicNativeRuntimePhase(phase: String): Boolean = phase in publicNativeRuntimePhases

fun validatePublicNativeDistributions(phase: String, androidDistribution: String?, iosDistribution: String?) {
    require(isPublicNativeRuntimePhase(phase)) { "Invalid public native runtime phase" }
    require(androidDistribution == "full" && iosDistribution == "appstore") {
        if (phase == "public-native-prime") "Public native prime requires explicit Full and App Store distributions"
        else "Public native ARM64 requires explicit Full and App Store distributions"
    }
}

// This only selects the declared CargoNdkBuild ABI input. Keep the existing
// package-task heuristic and four-ABI default unchanged; the sterile ARM64
// preparation invokes the same native task with the same profile ABI list.
fun selectNativeRustAbis(phase: String, buildsArm64BenchmarkApks: Boolean): List<String> =
    if (phase == "public-native-arm64" || (phase != "public-native-prime" && buildsArm64BenchmarkApks)) {
        listOf("arm64-v8a")
    } else {
        listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
    }

// Use the supported Gradle BuildFeatures service for effective CC state;
// check the request too so a conflicting flag cannot silently admit a phase.
// Build-cache admission is deliberately conservative until independently
// verified public-only cache consumption has its own supported guard.
internal fun validateRuntimeCacheMode(
    phase: String,
    configurationCacheRequested: Boolean?,
    configurationCacheActive: Boolean,
    buildCacheEnabled: Boolean,
) {
    if (phase !in isolatedRuntimePhases) return
    check(configurationCacheRequested != true && !configurationCacheActive) {
        "Isolated runtime phase requires configuration cache disabled"
    }
    check(phase !in setOf("private", "private-selector") || !buildCacheEnabled) {
        "Private runtime phase requires build cache disabled"
    }
}

// Construct with ObjectFactory.newInstance, which supports injecting Gradle
// services into managed objects. Personal local and synthetic host builds
// keep their existing cache behavior.
abstract class RuntimeCacheFeatures @Inject constructor(private val features: BuildFeatures) {
    fun validate(phase: String, buildCacheEnabled: Boolean) {
        if (phase !in isolatedRuntimePhases) return
        val cache = features.configurationCache
        validateRuntimeCacheMode(phase, cache.requested.orNull, cache.active.get(), buildCacheEnabled)
    }
}

fun validateProducerDistributions(androidDistribution: String?, iosDistribution: String?) {
    require(androidDistribution in setOf("full", "playstore") && iosDistribution == "appstore") {
        "Compiler producer requires explicit distribution and App Store"
    }
}

fun selectRuntimeConfigPhase(requested: String?, githubActions: Boolean): String {
    val phase = requested ?: "local"
    check(phase in runtimePhases) { "Invalid runtime ABI phase" }
    check(!githubActions || phase != "local") { "CI must explicitly select an isolated runtime phase" }
    return phase
}

fun validateRuntimeBuildRequest(phase: String, githubActions: Boolean, requestedTasks: List<String>) {
    if (phase == "private-selector") {
        check(requestedTasks == listOf(":composeApp:writeLegacyBenchmarkHostDistributions")) {
            "Private distribution selector requires its exact harmless task"
        }
        return
    }
    if (isPublicNativeRuntimePhase(phase)) {
        check(requestedTasks == listOf(":androidApp:buildRust")) {
            if (phase == "public-native-prime") "Public native prime requires the exact native build request"
            else "Public native ARM64 requires the exact native build request"
        }
        return
    }
    selectRuntimeConfigPhase(phase, githubActions)
    when (phase) {
        "producer" -> check(requestedTasks == listOf(":composeApp:compileAndroidMain")) {
            "Compiler producer requires exact compile task"
        }
        "host-synthetic" -> check(requestedTasks.isNotEmpty() && requestedTasks.all {
            it in setOf(":composeApp:testAndroidHostTest", ":composeApp:compileAndroidHostTest",
                ":buildSrc:test", "testAndroidHostTest")
        }) { "Synthetic host requires explicit host-only tasks" }
    }
}

private val producerForbiddenNames = runtimeFields.map { it.key }.toSet() + setOf(
    "GITHUB_TOKEN", "GH_TOKEN", "ACTIONS_RUNTIME_TOKEN", "SENTRY_AUTH_TOKEN",
    "NUVIO_ANDROID_DISTRIBUTION", "NUVIO_IOS_DISTRIBUTION",
    "NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64", "RELEASE_PROPERTIES_BASE64",
    "RELEASE_KEYSTORE_BASE64", "TRAKT_CLIENT_SECRET", "SIMKL_CLIENT_SECRET",
)
private val producerForbiddenPrefixes = listOf("NUVIO_RELEASE_", "SENTRY_", "ORG_GRADLE_PROJECT_", "GRADLE_PROJECT_")

internal fun readRuntimeProperties(file: File, strictRegular: Boolean = false): Properties = Properties().apply {
    try {
        val path = file.toPath()
        if (strictRegular) {
            if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) return@apply
            check(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                "Runtime properties must be a regular file"
            }
            Files.newInputStream(path, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS).use(::load)
        } else if (file.exists()) file.inputStream().use(::load)
    } catch (_: IOException) {
        error("Unable to read runtime configuration")
    } catch (_: IllegalArgumentException) {
        error("Malformed runtime configuration")
    }
}

fun readRuntimeBuildProperties(
    phase: String, file: File, githubActions: Boolean,
    environment: (String) -> String?, environmentNames: () -> Set<String>,
): Properties {
    selectRuntimeConfigPhase(phase, githubActions)
    if (phase == "producer") {
        check(environmentNames().none { name ->
            name in producerForbiddenNames || producerForbiddenPrefixes.any { name.startsWith(it) }
        }) { "Forbidden compiler-producer environment input" }
        check(Files.notExists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            "Compiler-producer runtime properties must be absent"
        }
        return Properties()
    }
    if (phase == "host-synthetic" || isPublicNativeRuntimePhase(phase)) {
        check(environmentNames().none { name ->
            name in producerForbiddenNames || producerForbiddenPrefixes.any { name.startsWith(it) }
        }) {
            when (phase) {
                "host-synthetic" -> "Forbidden synthetic host environment input"
                "public-native-prime" -> "Forbidden public native-prime environment input"
                else -> "Forbidden public native-ARM64 environment input"
            }
        }
    }
    val props = readRuntimeProperties(
        file, strictRegular = githubActions || phase in setOf("host-synthetic", "private", "private-selector") ||
            isPublicNativeRuntimePhase(phase),
    )
    if (phase == "host-synthetic" || isPublicNativeRuntimePhase(phase)) validateSyntheticHost(props, environment)
    return props
}

// This is an admission check, not an external cache isolation mechanism.
// CI must separately isolate the private Gradle home, disable build/config
// cache publication, and never export runtime task artifacts or state.
internal fun admitRuntimePhase(phase: String, role: String, githubActions: Boolean) {
    check(role in setOf("host", "package", "ios")) { "Invalid runtime ABI role" }
    selectRuntimeConfigPhase(phase, githubActions)
    check(phase != "producer") { "Runtime values are forbidden in compiler-producer phase" }
    check(phase != "private-selector") { "Runtime backend generation is forbidden in distribution-selector phase" }
    check(!isPublicNativeRuntimePhase(phase)) {
        if (phase == "public-native-prime") "Runtime backend generation is forbidden in public native-prime phase"
        else "Runtime backend generation is forbidden in public native-ARM64 phase"
    }
    check(phase != "host-synthetic" || role == "host") { "Synthetic host runtime cannot be packaged" }
    check(!githubActions || phase != "local") { "CI must explicitly select an isolated runtime phase" }
}

internal fun validateSyntheticHost(props: Properties, environment: (String) -> String?) {
    // The existing exclusively-created host fixture is independently fixed by
    // scripts/ci/prepare-host-runtime-properties.py. Refuse accidental real
    // credentials or unexpected inputs before producing its cacheable consumer.
    val expectedOverrides = mapOf(
        "NUVIO_SUPABASE_URL" to "https://host-validation.example.invalid",
        "NUVIO_SUPABASE_ANON_KEY" to "synthetic-host-publishable-key",
        "TMDB_API_KEY" to "synthetic-host-bundled-key",
        "CONTRIBUTIONS_URL" to "https://host-validation.example.invalid/contributors",
        "SUPPORTERS_WALL_URL" to "https://host-validation.example.invalid/supporters",
    )
    val allowed = runtimeFields.map { it.key }.toSet() + setOf(
        "NUVIO_ANDROID_DISTRIBUTION", "NUVIO_IOS_DISTRIBUTION",
    )
    check(props.stringPropertyNames().all { it in allowed }) { "Unexpected host runtime property" }
    check(props.getProperty("NUVIO_ANDROID_DISTRIBUTION") == "playstore" &&
        props.getProperty("NUVIO_IOS_DISTRIBUTION") == "appstore") { "Invalid host runtime distribution" }
    check(runtimeFields.none { environment(it.key) != null } &&
        listOf("NUVIO_LOCAL_PROPERTIES_BASE64", "LOCAL_PROPERTIES_BASE64", "RELEASE_PROPERTIES_BASE64")
            .none { environment(it) != null }) { "Unexpected host runtime environment" }
    val values = resolveRuntimeConfig(props, environment)
    check(values.all { (field, value) ->
        value == (expectedOverrides[field.key] ?: field.fallback)
    }) { "Invalid synthetic host runtime values" }
}

internal fun legacyHostDistributionReceipt(androidDistribution: String, iosDistribution: String): String {
    check(androidDistribution in setOf("full", "playstore") &&
        iosDistribution in setOf("full", "appstore")) { "Invalid selected legacy host distribution" }
    return "android=$androidDistribution\nios=$iosDistribution\n"
}

@DisableCachingByDefault(because = "Small private-job distribution selector receipt")
abstract class WriteLegacyBenchmarkHostDistributions : DefaultTask() {
    init { doNotTrackState("Always resolve current selected host distributions") }

    @get:Internal
    abstract val phase: Property<String>

    @get:Internal
    abstract val privateBuildRoot: DirectoryProperty

    @get:Input
    abstract val selectedAndroidDistribution: Property<String>

    @get:Input
    abstract val selectedIosDistribution: Property<String>

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun writeReceipt() {
        check(phase.get() == "private-selector") { "Distribution selector requires its isolated phase" }
        val text = legacyHostDistributionReceipt(selectedAndroidDistribution.get(), selectedIosDistribution.get())
        val root = privateBuildRoot.get().asFile
        val target = requirePrivateRegularFileOrAbsent(root, outputFile.get().asFile)
        requirePrivateOutputPath(root, target.parent.toFile())
        Files.createDirectories(target.parent)
        requirePrivateRegularFileOrAbsent(root, target.toFile())
        val pending = Files.createTempFile(target.parent, ".legacy-distribution-", ".tmp")
        try {
            Files.writeString(
                pending, text, Charsets.US_ASCII,
                StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING,
                LinkOption.NOFOLLOW_LINKS,
            )
            requirePrivateRegularFileOrAbsent(root, target.toFile())
            Files.move(pending, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(pending)
        }
    }
}

@DisableCachingByDefault(because = "Small deterministic compile-only runtime ABI stub")
abstract class GenerateRuntimeConfigAbiStub : DefaultTask() {
    @get:Input
    val compilerIdentity: String
        get() = "${System.getProperty("java.vendor")}:${System.getProperty("java.runtime.version")}"

    @get:OutputFile
    abstract val outputJar: RegularFileProperty

    @TaskAction
    fun generate() = writeJavaAbiJar(
        runtimeBackendSource(null), RUNTIME_BACKEND_CLASS, outputJar.get().asFile, temporaryDir,
    )
}

// The build root is an explicitly selected Gradle output boundary. Check
// descendants without resolving symlinks. The surrounding checkout must still
// be private and stable; these checks do not claim hostile same-uid race safety.
internal fun requirePrivateOutputPath(root: File, child: File): Path {
    val boundary = root.toPath().toAbsolutePath().normalize()
    val target = child.toPath().toAbsolutePath()
    check(target == target.normalize() && target.startsWith(boundary)) {
        "Runtime ABI output escaped its build root"
    }
    fun checkPath(path: Path, directory: Boolean) {
        check(!Files.isSymbolicLink(path)) { "Runtime ABI output symlink rejected" }
        if (directory && Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            check(Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                "Runtime ABI output ancestor is not a directory"
            }
        }
    }
    checkPath(boundary, true)
    var current = boundary
    for (segment in boundary.relativize(target)) {
        current = current.resolve(segment)
        checkPath(current, current != target)
    }
    return target
}

internal fun requirePrivateRegularFileOrAbsent(root: File, child: File): Path {
    val target = requirePrivateOutputPath(root, child)
    check(Files.notExists(target, LinkOption.NOFOLLOW_LINKS) ||
        Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
        "Runtime ABI output is not a regular file"
    }
    return target
}

internal fun preflightPrivateRuntimeBackend(buildRoot: File, output: File, temporaryDirectory: File) {
    requirePrivateRegularFileOrAbsent(buildRoot, output)
    val temporary = requirePrivateOutputPath(buildRoot, temporaryDirectory)
    check(Files.isDirectory(temporary, LinkOption.NOFOLLOW_LINKS)) {
        "Runtime ABI temporary directory is not a directory"
    }
}

internal fun generatePrivateRuntimeBackend(
    buildRoot: File,
    output: File,
    temporaryDirectory: File,
    readValues: () -> Map<RuntimeField, String>,
) {
    // Preflight before evaluating the private value supplier, then the
    // archive writer rechecks paths before compilation/publication.
    preflightPrivateRuntimeBackend(buildRoot, output, temporaryDirectory)
    writeJavaAbiJar(
        runtimeBackendSource(readValues()), RUNTIME_BACKEND_CLASS,
        output, temporaryDirectory, buildRoot,
    )
}

internal fun preflightPrivateIosRuntimeConfigs(
    buildRoot: File,
    outputDir: File,
    expected: Set<String>,
): Map<String, Path> {
    val out = requirePrivateOutputPath(buildRoot, outputDir)
    val destinations = expected.associateWith { relative ->
        val path = Path.of(relative)
        check(!path.isAbsolute && path == path.normalize()) { "Invalid iOS runtime ABI output path" }
        requirePrivateRegularFileOrAbsent(buildRoot, out.resolve(path).toFile()).also {
            check(it.startsWith(out) && it != out) { "Invalid iOS runtime ABI output path" }
        }
    }
    check(destinations.values.toSet().size == expected.size) { "Duplicate iOS runtime ABI output" }
    val directories = destinations.values.flatMap { file ->
        generateSequence(file.parent) { it.parent }.takeWhile { it.startsWith(out) }.toList()
    }.toSet() + out
    // No directory creation here: reject invalid paths before private values
    // are read. Stream only the fixed expected tree without following links.
    if (!Files.notExists(out, LinkOption.NOFOLLOW_LINKS)) {
        check(Files.isDirectory(out, LinkOption.NOFOLLOW_LINKS)) { "Unexpected iOS runtime ABI output" }
        Files.walk(out).use { paths ->
            paths.forEach { path ->
                check(!Files.isSymbolicLink(path)) { "iOS runtime ABI output symlink rejected" }
                check(
                    (path in directories && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) ||
                        (path in destinations.values && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                ) { "Unexpected iOS runtime ABI output" }
            }
        }
    }
    return destinations
}

internal fun writePrivateIosRuntimeConfigs(
    buildRoot: File,
    outputDir: File,
    expected: Map<String, String>,
) {
    val destinations = preflightPrivateIosRuntimeConfigs(buildRoot, outputDir, expected.keys)
        .map { (relative, target) -> target to expected.getValue(relative) }
        .toMap()
    Files.createDirectories(requirePrivateOutputPath(buildRoot, outputDir))
    destinations.forEach { (target, text) ->
        requirePrivateOutputPath(buildRoot, target.parent.toFile())
        Files.createDirectories(target.parent)
        requirePrivateRegularFileOrAbsent(buildRoot, target.toFile())
        val pending = Files.createTempFile(target.parent, ".runtime-abi-", ".tmp")
        try {
            Files.writeString(
                pending, text, Charsets.UTF_8,
                StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING,
                LinkOption.NOFOLLOW_LINKS,
            )
            requirePrivateRegularFileOrAbsent(buildRoot, target.toFile())
            Files.move(pending, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(pending)
        }
    }
}

abstract class PrivateRuntimeConfigTask : DefaultTask() {
    init {
        // Exact runtime values must not enter this task's Gradle input snapshots
        // or build cache. Packaging and tests still consume the actual output;
        // secret-bearing consumer cache isolation is independently mandatory.
        doNotTrackState("Runtime configuration values are private local inputs")
    }

    @get:Internal
    abstract val privateBuildRoot: DirectoryProperty

    @get:Internal
    abstract val localPropertiesFile: RegularFileProperty

    @get:Internal
    abstract val phase: Property<String>

    @get:Internal
    abstract val role: Property<String>

    internal fun readValues(): Map<RuntimeField, String> {
        val selectedPhase = phase.get()
        admitRuntimePhase(selectedPhase, role.get(), System.getenv("GITHUB_ACTIONS") == "true")
        val props = readRuntimeBuildProperties(
            selectedPhase, localPropertiesFile.get().asFile, System.getenv("GITHUB_ACTIONS") == "true",
            System::getenv, { System.getenv().keys },
        )
        return resolveRuntimeConfig(props, System::getenv)
    }
}

@DisableCachingByDefault(because = "Private runtime implementation must not enter build-cache state")
abstract class GenerateRuntimeConfigBackend : PrivateRuntimeConfigTask() {
    @get:OutputFile
    abstract val outputJar: RegularFileProperty

    @TaskAction
    fun generate() = generatePrivateRuntimeBackend(
        privateBuildRoot.get().asFile, outputJar.get().asFile, temporaryDir, ::readValues,
    )
}

@DisableCachingByDefault(because = "Private iOS runtime source must not enter build-cache state")
abstract class GenerateIosRuntimeConfigs : PrivateRuntimeConfigTask() {
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() = generatePrivateIosRuntimeConfigs(
        privateBuildRoot.get().asFile, outputDir.get().asFile, ::readValues,
    )
}

internal fun generatePrivateIosRuntimeConfigs(
    buildRoot: File,
    out: File,
    readValues: () -> Map<RuntimeField, String>,
) {
    val owners = runtimeFields.groupBy { it.packageName to it.objectName }
    fun relative(owner: Pair<String, String>) = owner.first.replace('.', '/') + "/${owner.second}.kt"
    preflightPrivateIosRuntimeConfigs(buildRoot, out, owners.keys.map(::relative).toSet())
    val values = readValues()
    check(values.keys == runtimeFields.toSet()) { "Invalid iOS runtime ABI field inventory" }
    val expected = owners.map { (owner, fields) ->
        val (packageName, objectName) = owner
        val members = fields.joinToString("\n") {
            "    actual val ${it.name}: String = ${values.getValue(it).toKotlinStringLiteral()}"
        }
        relative(owner) to "package $packageName\n\nactual object $objectName {\n$members\n}\n"
    }.toMap()
    writePrivateIosRuntimeConfigs(buildRoot, out, expected)
}
