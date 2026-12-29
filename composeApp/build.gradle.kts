import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.BuiltArtifactsLoader
import com.android.build.api.variant.KotlinMultiplatformAndroidComponentsExtension
import com.android.build.api.variant.VariantOutputConfiguration
import com.nuvio.build.OutlineStringLayoutsTask
import com.nuvio.build.toKotlinStringLiteral
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.process.CommandLineArgumentProvider
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.TestExecutable
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask
import java.util.Properties
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Explicit research only: bind the nested device-test producer through AGP's public artifact API. */
abstract class PrepareHeroHardwareDeviceManifestTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val mergedManifest: RegularFileProperty

    @get:OutputFile
    abstract val evidenceFile: RegularFileProperty

    @TaskAction
    fun prepare() {
        val input = mergedManifest.get().asFile
        check(input.isFile && !Files.isSymbolicLink(input.toPath())) {
            "HOLD: missing/indirect nested device-test merged manifest"
        }
        val limit = 2 * 1024 * 1024
        val bytes = input.inputStream().use { it.readNBytes(limit + 1) }
        check(bytes.isNotEmpty() && bytes.size <= limit) { "HOLD: invalid merged manifest evidence size" }
        val output = evidenceFile.get().asFile
        check(!Files.isSymbolicLink(output.toPath())) { "HOLD: indirect manifest evidence output" }
        output.parentFile.mkdirs()
        output.writeBytes(bytes)
        logger.lifecycle("HERO-HARDWARE CHECKPOINT AGP-device-merged-manifest bytes=${bytes.size}")
    }
}

abstract class LocateHeroHardwareDeviceApkTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val apkDirectory: DirectoryProperty

    @get:Internal
    abstract val artifactsLoader: Property<BuiltArtifactsLoader>

    @get:Input
    abstract val expectedComponentName: Property<String>

    @get:Input
    abstract val expectedApplicationId: Property<String>

    @get:OutputFile
    abstract val reportFile: RegularFileProperty

    @TaskAction
    fun locate() {
        val expected = "com.nuvio.herooptics.research"
        check(expectedApplicationId.get() == expected) { "HOLD: unexpected device-test applicationId provider" }
        val directory = apkDirectory.get()
        val folder = directory.asFile
        check(folder.isDirectory && !Files.isSymbolicLink(folder.toPath())) { "HOLD: missing/indirect APK artifact directory" }

        // Use the AGP loader tied to this exact nested device-test component,
        // never guess a filename, scan build outputs, or select by timestamp.
        val built = checkNotNull(artifactsLoader.get().load(directory)) { "HOLD: missing AGP built artifact metadata" }
        check(built.artifactType == SingleArtifact.APK &&
            built.applicationId == expected &&
            built.variantName == expectedComponentName.get()
        ) { "HOLD: unexpected nested device-test artifact identity: ${built.applicationId}/${built.variantName}" }
        val element = built.elements.singleOrNull() ?: error("HOLD: expected a single self-instrumenting APK output")
        check(element.outputType == VariantOutputConfiguration.OutputType.SINGLE && element.filters.isEmpty()) {
            "HOLD: split or non-single device-test APK"
        }

        // AGP 9.5.3 PackageApplication places the final metadata beside
        // SingleArtifact.APK, and its loader resolves outputFile to that directory.
        val metadata = folder.resolve("output-metadata.json")
        val apk = File(element.outputFile)
        check(metadata.isFile && !Files.isSymbolicLink(metadata.toPath()) &&
            apk.isFile && !Files.isSymbolicLink(apk.toPath()) &&
            apk.canonicalFile.parentFile == folder.canonicalFile &&
            metadata.canonicalFile.parentFile == folder.canonicalFile &&
            apk.extension == "apk"
        ) { "HOLD: device-test artifact paths do not identify one direct APK and its metadata" }

        val report = reportFile.get().asFile
        check(!Files.isSymbolicLink(report.toPath())) { "HOLD: indirect research report output" }
        val fields = linkedMapOf(
            "applicationId" to built.applicationId,
            "variantName" to built.variantName,
            "apk" to apk.canonicalPath,
            "metadata" to metadata.canonicalPath,
        )
        check(fields.values.all { value -> value.none { it == '\n' || it == '\r' } }) {
            "HOLD: invalid research report field"
        }
        report.parentFile.mkdirs()
        report.writeText(fields.entries.joinToString("\n", postfix = "\n") { "${it.key}=${it.value}" })
        logger.lifecycle("HERO-HARDWARE CHECKPOINT AGP-device-artifact applicationId=${built.applicationId} component=${built.variantName}")
    }
}

abstract class GenerateRuntimeConfigsTask : DefaultTask() {
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:InputFiles
    abstract val localPropertiesFile: RegularFileProperty

    @get:Input
    abstract val appVersionName: Property<String>

    @get:Input
    abstract val appVersionCode: Property<Int>

    @get:Input
    abstract val supabaseUrl: Property<String>

    @get:Input
    abstract val supabaseAnonKey: Property<String>

    @get:Input
    abstract val supabaseFallbackUrl: Property<String>

    @get:Input
    abstract val sentryDsn: Property<String>

    @get:Input
    abstract val tmdbApiKey: Property<String>

    @TaskAction
    fun generate() {
        val props = Properties()
        localPropertiesFile.asFile.orNull?.takeIf { it.exists() }?.inputStream()?.use { props.load(it) }

        val outDir = outputDir.get().asFile
        outDir.resolve("com/nuvio/app/core/network").apply {
            mkdirs()
            resolve("SupabaseConfig.kt").writeText(
                """
                |package com.nuvio.app.core.network
                |
                |object SupabaseConfig {
                |    const val URL = ${supabaseUrl.get().toKotlinStringLiteral()}
                |    const val ANON_KEY = ${supabaseAnonKey.get().toKotlinStringLiteral()}
                |    const val FALLBACK_URL = ${supabaseFallbackUrl.get().toKotlinStringLiteral()}
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/core/diagnostics").apply {
            mkdirs()
            resolve("SentryConfig.kt").writeText(
                """
                |package com.nuvio.app.core.diagnostics
                |
                |object SentryConfig {
                |    const val DSN = ${sentryDsn.get().toKotlinStringLiteral()}
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/tmdb").apply {
            mkdirs()
            resolve("TmdbConfig.kt").writeText(
                """
                |package com.nuvio.app.features.tmdb
                |
                |object TmdbConfig {
                |    const val API_KEY = ${tmdbApiKey.get().toKotlinStringLiteral()}
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/trakt").apply {
            mkdirs()
            resolve("TraktConfig.kt").writeText(
                """
                |package com.nuvio.app.features.trakt
                |
                |object TraktConfig {
                |    const val CLIENT_ID = ${props.getProperty("TRAKT_CLIENT_ID", "").toKotlinStringLiteral()}
                |    const val REDIRECT_URI = ${props.getProperty("TRAKT_REDIRECT_URI", "nuvio://auth/trakt").toKotlinStringLiteral()}
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/simkl").apply {
            mkdirs()
            resolve("SimklConfig.kt").writeText(
                """
                |package com.nuvio.app.features.simkl
                |
                |object SimklConfig {
                |    const val CLIENT_ID = ${props.getProperty("SIMKL_CLIENT_ID", "").toKotlinStringLiteral()}
                |    const val REDIRECT_URI = ${props.getProperty("SIMKL_REDIRECT_URI", "nuvio://auth/simkl").toKotlinStringLiteral()}
                |    const val APP_NAME = ${props.getProperty("SIMKL_APP_NAME", "nuvio").toKotlinStringLiteral()}
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/mdblist").apply {
            mkdirs()
            resolve("MdbListConfig.kt").writeText(
                """
                |package com.nuvio.app.features.mdblist
                |
                |object MdbListConfig {
                |    const val CLIENT_ID = ${props.getProperty("MDBLIST_CLIENT_ID", "").toKotlinStringLiteral()}
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/player/skip").apply {
            mkdirs()
            resolve("IntroDbConfig.kt").writeText(
                """
                |package com.nuvio.app.features.player.skip
                |
                |object IntroDbConfig {
                |    const val URL = ${props.getProperty("INTRODB_API_URL", "").toKotlinStringLiteral()}
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/details").apply {
            mkdirs()
            resolve("ImdbEpisodeRatingsConfig.kt").writeText(
                """
                |package com.nuvio.app.features.details
                |
                |object ImdbEpisodeRatingsConfig {
                |    const val IMDB_RATINGS_API_BASE_URL = ${props.getProperty("IMDB_RATINGS_API_BASE_URL", "").toKotlinStringLiteral()}
                |    const val IMDB_TAPFRAME_API_BASE_URL = ${props.getProperty("IMDB_TAPFRAME_API_BASE_URL", "").toKotlinStringLiteral()}
                |    const val OMDB_API_KEY = ${props.getProperty("OMDB_API_KEY", "").toKotlinStringLiteral()}
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/debrid").apply {
            mkdirs()
            resolve("PremiumizeConfig.kt").writeText(
                """
                |package com.nuvio.app.features.debrid
                |
                |object PremiumizeConfig {
                |    const val CLIENT_ID = ${props.getProperty("PREMIUMIZE_CLIENT_ID", "").toKotlinStringLiteral()}
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/core/build").apply {
            mkdirs()
            resolve("AppVersionConfig.kt").writeText(
                """
                |package com.nuvio.app.core.build
                |
                |object AppVersionConfig {
                |    const val VERSION_NAME = ${appVersionName.get().toKotlinStringLiteral()}
                |    const val VERSION_CODE = ${appVersionCode.get()}
                |}
                """.trimMargin()
            )
        }

        outDir.resolve("com/nuvio/app/features/settings").apply {
            mkdirs()
            resolve("CommunityConfig.kt").writeText(
                """
                |package com.nuvio.app.features.settings
                |
                |object CommunityConfig {
                |    const val CONTRIBUTIONS_URL = ${props.getProperty("CONTRIBUTIONS_URL", "").toKotlinStringLiteral()}
                |    const val SUPPORTERS_WALL_URL = ${props.getProperty("SUPPORTERS_WALL_URL", "https://nuvio.tv/api/supporters/wall").toKotlinStringLiteral()}
                |    const val DONATIONS_BASE_URL = ${props.getProperty("DONATIONS_BASE_URL", "").toKotlinStringLiteral()}
                |    const val DONATIONS_DONATE_URL = ${props.getProperty("DONATIONS_DONATE_URL", "").toKotlinStringLiteral()}
                |}
                """.trimMargin()
            )
        }
    }
}

fun readXcconfigValue(file: File, key: String): String? {
    if (!file.exists()) return null
    return file.readLines()
        .asSequence()
        .map(String::trim)
        .filter { it.isNotEmpty() && !it.startsWith("#") && it.contains('=') }
        .map { line ->
            val separatorIndex = line.indexOf('=')
            line.substring(0, separatorIndex).trim() to line.substring(separatorIndex + 1).trim()
        }
        .firstOrNull { (entryKey, _) -> entryKey == key }
        ?.second
}

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinxSerialization)
}

// This module consumes generated Res accessors from commonMain source files.
// Force generation rather than relying on Gradle plugin auto-detection.
compose.resources {
    generateResClass = always
}

val supabaseProps = Properties().apply {
    val propsFile = rootProject.file("local.properties")
    if (propsFile.exists()) propsFile.inputStream().use { load(it) }
}
val appVersionConfigFile = rootProject.file("iosApp/Configuration/Version.xcconfig")
val releaseAppVersionName = providers.gradleProperty("nuvio.app.versionName").orNull
    ?: readXcconfigValue(appVersionConfigFile, "MARKETING_VERSION")
    ?: error("MARKETING_VERSION is missing from ${appVersionConfigFile.path}")
val iosReleaseDisabledPhases = providers.gradleProperty("nuvio.ios.releaseDisablePhases").orNull
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
val releaseAppVersionCode = readXcconfigValue(appVersionConfigFile, "CURRENT_PROJECT_VERSION")
    ?.toIntOrNull()
    ?: error("CURRENT_PROJECT_VERSION is missing or invalid in ${appVersionConfigFile.path}")
val iosDistribution = (
    providers.gradleProperty("nuvio.ios.distribution").orNull
        ?: System.getenv("NUVIO_IOS_DISTRIBUTION")
        ?: supabaseProps.getProperty("NUVIO_IOS_DISTRIBUTION")
        ?: "appstore"
    ).trim().lowercase()
require(iosDistribution == "appstore" || iosDistribution == "full") {
    "NUVIO_IOS_DISTRIBUTION must be 'appstore' or 'full'."
}
val iosDistributionSourceDir = if (iosDistribution == "full") {
    "src/iosFull/kotlin"
} else {
    "src/iosAppStore/kotlin"
}
val iosFrameworkBundleId = "com.nuvio.media"
val nuvioEngineAppleFramework = rootProject.file("../nuvio-engine/platform/apple/NuvioEngine.xcframework")
val fullCommonSourceDir = project.file("src/fullCommonMain/kotlin")
val generatedRuntimeConfigDir = layout.buildDirectory.dir("generated/runtime-config/kotlin")
val requestedGradleTasks = gradle.startParameter.taskNames.map { taskName ->
    taskName.substringAfterLast(':').lowercase()
}
val requestedAndroidDistributions = requestedGradleTasks.mapNotNull { taskName ->
    when {
        "playstore" in taskName -> "playstore"
        "full" in taskName -> "full"
        else -> null
    }
}.toSet()
require(requestedAndroidDistributions.size <= 1) {
    "Build Android full and playstore distributions separately, or set -Pnuvio.android.distribution=full|playstore."
}
val configuredAndroidDistribution = providers.gradleProperty("nuvio.android.distribution").orNull
    ?: supabaseProps.getProperty("NUVIO_ANDROID_DISTRIBUTION")
val isAmbiguousAndroidPackageTask = requestedGradleTasks.any { taskName ->
    taskName == "build" ||
        taskName.startsWith("assemble") ||
        taskName.startsWith("bundle")
} && requestedAndroidDistributions.isEmpty()
require(configuredAndroidDistribution != null || !isAmbiguousAndroidPackageTask) {
    "Set -Pnuvio.android.distribution=full|playstore for aggregate Android assemble/bundle tasks."
}
val androidDistribution = (
    configuredAndroidDistribution
        ?: requestedAndroidDistributions.singleOrNull()
        ?: "playstore"
    ).trim().lowercase()
require(androidDistribution == "playstore" || androidDistribution == "full") {
    "nuvio.android.distribution must be 'playstore' or 'full'."
}
val androidDistributionSourceDir = if (androidDistribution == "full") {
    "src/androidFull/kotlin"
} else {
    "src/androidPlaystore/kotlin"
}
val runtimeLocalProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use(::load)
    }
}

fun runtimeConfigValue(key: String, fallback: String = ""): String =
    runtimeLocalProperties.getProperty(key)?.trim()?.takeIf { it.isNotBlank() }
        ?: providers.environmentVariable(key).orNull?.trim()?.takeIf { it.isNotBlank() }
        ?: fallback

fun runtimeConfigBoolean(key: String, default: Boolean): Boolean =
    when (runtimeConfigValue(key).lowercase()) {
        "1", "true", "yes", "y", "on" -> true
        "0", "false", "no", "n", "off" -> false
        else -> default
    }

val generateRuntimeConfigs = tasks.register<GenerateRuntimeConfigsTask>("generateRuntimeConfigs") {
    outputDir.set(generatedRuntimeConfigDir)
    localPropertiesFile.set(rootProject.layout.projectDirectory.file("local.properties"))
    appVersionName.set(releaseAppVersionName)
    appVersionCode.set(releaseAppVersionCode)
    supabaseUrl.set(runtimeConfigValue("NUVIO_SUPABASE_URL"))
    supabaseAnonKey.set(runtimeConfigValue("NUVIO_SUPABASE_ANON_KEY"))
    supabaseFallbackUrl.set(runtimeConfigValue("NUVIO_SUPABASE_FALLBACK_URL"))
    sentryDsn.set(runtimeConfigValue("SENTRY_DSN"))
    tmdbApiKey.set(runtimeConfigValue("TMDB_API_KEY"))
}

tasks.withType<KotlinCompilationTask<*>>().configureEach {
    dependsOn(generateRuntimeConfigs)
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
    if (providers.gradleProperty("nuvio.composeCompilerReports").map(String::toBoolean).getOrElse(false)) {
        reportsDestination.set(layout.buildDirectory.dir("compose_compiler"))
        metricsDestination.set(layout.buildDirectory.dir("compose_compiler"))
    }
}


abstract class DownloadAudioSyncRuntimeTask : DefaultTask() {
    @get:Input
    abstract val version: Property<String>

    @get:Input
    abstract val artifactName: Property<String>

    @get:Input
    abstract val sha256: Property<String>

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun download() {
        val aar = outputFile.get().asFile
        aar.parentFile.mkdirs()
        val partial = File(aar.path + ".part")
        val url = URI(
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/v${version.get()}/${artifactName.get()}"
        )
        try {
            url.toURL().openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 60_000
            }.getInputStream().use { input ->
                partial.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
            }
            // Stream the digest instead of loading the 40 MB static-link AAR into Gradle heap at once.
            val digest = MessageDigest.getInstance("SHA-256")
            Files.newInputStream(partial.toPath()).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            check(actualSha256 == sha256.get()) {
                "Checksum mismatch for $url: expected ${sha256.get()}, got $actualSha256"
            }
            Files.move(partial.toPath(), aar.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            partial.delete()
        }
    }
}

// Latest stable upstream static-link Android speech runtime. ONNX Runtime is linked into the
// Sherpa JNI library, avoiding a separate shared ORT library and reducing the packaged AAR size.
// Download only during Android builds and verify the official release artifact before use.
val sherpaOnnxVersion = "2.0.4"
val sherpaOnnxAarAsset = "sherpa-onnx-static-link-onnxruntime-$sherpaOnnxVersion.aar"
val sherpaOnnxSha256 = "0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087"
val sherpaOnnxAar = layout.buildDirectory.file("audio-sync/$sherpaOnnxAarAsset")
val downloadAudioSyncRuntime = tasks.register<DownloadAudioSyncRuntimeTask>("downloadAudioSyncRuntime") {
    version.set(sherpaOnnxVersion)
    artifactName.set(sherpaOnnxAarAsset)
    sha256.set(sherpaOnnxSha256)
    outputFile.set(sherpaOnnxAar)
}

kotlin {
    android {
        namespace = "com.nuvio.app"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        androidResources.enable = true
        withHostTest { isIncludeAndroidResources = true }
        // Detached research only; normal host and app APK tasks never opt in.
        if (providers.gradleProperty("nuvio.heroWindowEvidence").orNull == "true") {
            // AGP 9.5.3 KMP derives device-test applicationId from testNamespace;
            // the withDeviceTest applicationId setter is not consumed on that path.
            testNamespace = "com.nuvio.herooptics.research"
            withDeviceTest {
                instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                execution = "HOST"
            }
        }

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }
    
    val iosTargets = listOf(
        iosArm64(),
        iosSimulatorArm64()
    )

    iosTargets.forEach { iosTarget ->
        val nuvioEngineSlice = if (iosTarget.name == "iosArm64") {
            "ios-arm64"
        } else {
            "ios-arm64_x86_64-simulator"
        }
        val nuvioEngineSliceDirectory = nuvioEngineAppleFramework.resolve(nuvioEngineSlice)
        iosTarget.compilations.getByName("main") {
            cinterops {
                create("commoncrypto") {
                    defFile(project.file("src/nativeInterop/cinterop/commoncrypto.def"))
                    compilerOpts("-I${project.projectDir}/src/nativeInterop/cinterop")
                }
                create("appicon") {
                    defFile(project.file("src/nativeInterop/cinterop/appicon.def"))
                    compilerOpts("-I${project.projectDir}/src/nativeInterop/cinterop")
                }
                if (iosDistribution == "full") {
                    check(nuvioEngineSliceDirectory.resolve("libCNuvioEngine.a").isFile) {
                        "Build the local Nuvio Engine Apple XCFramework before compiling iOS Full."
                    }
                    create("nuvioengine") {
                        defFile(project.file("src/nativeInterop/cinterop/nuvioengine.def"))
                        compilerOpts("-I${nuvioEngineSliceDirectory.resolve("Headers").absolutePath}")
                        extraOpts("-libraryPath", nuvioEngineSliceDirectory.absolutePath)
                    }
                }
                configureEach {
                    extraOpts("-Xccall-mode", "direct")
                }
            }

            if (iosDistribution == "full") {
                defaultSourceSet.kotlin.srcDir(fullCommonSourceDir)
            }
            defaultSourceSet.kotlin.srcDir(project.file(iosDistributionSourceDir))
            defaultSourceSet.dependencies {
                implementation(libs.ktor.client.darwin)
                if (iosDistribution == "full") {
                    implementation(libs.quickjs.kt)
                    implementation(libs.ksoup)
                }
            }
        }

        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
            freeCompilerArgs += listOf("-Xbinary=bundleId=$iosFrameworkBundleId")
            iosReleaseDisabledPhases?.let { phases ->
                if (buildType == org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType.RELEASE) {
                    freeCompilerArgs += listOf("-Xdisable-phases=$phases")
                }
            }

            // Biometric authentication and the profile PIN cache use Apple Security,
            // LocalAuthentication, and CoreFoundation APIs on every iOS distribution.
            linkerOpts(
                "-framework", "Security",
                "-framework", "LocalAuthentication",
                "-framework", "CoreFoundation",
            )
            if (iosDistribution == "full") {
                linkerOpts(
                    "-lc++",
                    "-framework", "SystemConfiguration",
                )
            }
        }

        if (iosTarget.name == "iosSimulatorArm64") {
            val testEntitlements = project.file("src/iosTest/resources/keychain-test.entitlements")
            iosTarget.binaries.withType<TestExecutable>().configureEach {
                linkerOpts("-sectcreate", "__TEXT", "__entitlements", testEntitlements.absolutePath)
                if (iosDistribution == "full") {
                    linkerOpts("-framework", "Security", "-framework", "SystemConfiguration")
                }
                linkTaskProvider.configure { inputs.file(testEntitlements) }
            }
        }
    }
    
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        all {
            languageSettings.optIn("coil3.annotation.ExperimentalCoilApi")
        }
        matching { it.name.startsWith("ios") }.configureEach {
            languageSettings.optIn("kotlinx.cinterop.BetaInteropApi")
        }
        val commonMain = getByName("commonMain") {
            kotlin.srcDir(generatedRuntimeConfigDir)
        }
        androidMain {
            kotlin.srcDir(project.file(androidDistributionSourceDir))
            if (androidDistribution == "full") {
                kotlin.srcDir(fullCommonSourceDir)
            }

            dependencies {
                implementation(files(sherpaOnnxAar).builtBy(downloadAudioSyncRuntime))
                implementation(libs.compose.uiToolingPreview)
                implementation(libs.androidx.appcompat)
                implementation(libs.androidx.documentfile)
                implementation(libs.androidx.exifinterface)
                implementation(libs.androidx.activity.compose)
                implementation(libs.androidx.core.splashscreen)
                implementation(libs.androidx.work.runtime)
                implementation(libs.androidx.biometric)
                implementation(libs.coil.gif)
                implementation("androidx.recyclerview:recyclerview:1.4.0")
                implementation("com.squareup.okhttp3:okhttp:4.12.0")
                implementation(libs.re2j)
                implementation("com.google.code.gson:gson:2.11.0")
                // libass - atlas-based subtitle rendering (from NuvioMedia/nuvio-libass)
                implementation(files("libs/nuvio-libass-release.aar"))
                implementation(libs.ktor.client.okhttp)
                implementation(libs.sentry.android)
                implementation(libs.play.services.cast.framework)
                implementation(libs.androidx.mediarouter)
                // Use aligned Maven Media3 artifacts; the old local AAR copies were pinned to 1.8.0.
                implementation(libs.androidx.media3.exoplayer)
                implementation(libs.androidx.media3.exoplayer.hls)
                implementation(libs.androidx.media3.exoplayer.dash)
                implementation(libs.androidx.media3.exoplayer.smoothstreaming)
                implementation(libs.androidx.media3.exoplayer.rtsp)
                implementation(libs.androidx.media3.datasource)
                implementation(libs.androidx.media3.database)
                implementation(libs.androidx.media3.datasource.okhttp)
                implementation(libs.androidx.media3.decoder)
                implementation(libs.androidx.media3.effect)
                implementation(libs.androidx.media3.ui)
                implementation(libs.androidx.media3.session)
                implementation(libs.androidx.media3.common)
                implementation(libs.androidx.media3.container)
                implementation(libs.androidx.media3.extractor)
                implementation(libs.androidx.media3.inspector)
                implementation("com.google.guava:guava:33.3.1-android")
                implementation("androidx.annotation:annotation-experimental:1.3.1")
                implementation(libs.mpv.android.lib)
                // Gradle FileTree traversal order can vary between otherwise
                // identical checkouts. Preserve the dynamic local AAR family,
                // but normalize classpath root order before declaring it.
                val localDecoderAars = fileTree("libs") {
                    include("lib-decoder-*.aar", "lib-nuvio-engine-android-*.aar")
                }.files.sortedBy { it.name }
                implementation(files(localDecoderAars))
                if (androidDistribution == "full") {
                    implementation(files("libs/quickjs-kt-android-1.0.5-nuvio.aar"))
                    implementation(libs.ksoup)
                }
            }
        }
        val androidHostTest = getByName("androidHostTest") {
            dependencies {
                implementation("org.robolectric:robolectric:4.18.1")
                implementation("io.mockk:mockk:1.13.12")
                implementation("androidx.compose.ui:ui-test-junit4:${libs.versions.composeLibraries.get()}")
                implementation("androidx.compose.ui:ui-test-manifest:${libs.versions.composeLibraries.get()}")
                implementation("androidx.work:work-testing:${libs.versions.androidx.work.get()}")
                implementation("com.squareup.okhttp3:mockwebserver:5.3.2")
                implementation(libs.androidx.media3.decoder)
            }
            if (androidDistribution == "full") {
                kotlin.srcDir(project.file("src/androidFullHostTest/kotlin"))
            }
        }
        if (providers.gradleProperty("nuvio.heroWindowEvidence").orNull == "true") {
            getByName("androidDeviceTest") {
                dependencies {
                    implementation(libs.kotlin.testJunit)
                    implementation(libs.androidx.test.runner)
                    implementation(libs.androidx.test.core)
                    implementation(libs.androidx.testExt.junit)
                    implementation(libs.androidx.activity.compose)
                }
            }
        }
        commonMain.dependencies {
            implementation("io.coil-kt.coil3:coil-compose:${libs.versions.coil.get()}") {
                exclude(group = "org.jetbrains.skiko", module = "skiko")
            }
            implementation("io.coil-kt.coil3:coil-network-ktor3:${libs.versions.coil.get()}") {
                exclude(group = "org.jetbrains.skiko", module = "skiko")
            }
            implementation("io.coil-kt.coil3:coil-network-cache-control:${libs.versions.coil.get()}") {
                exclude(group = "org.jetbrains.skiko", module = "skiko")
            }
            implementation("io.coil-kt.coil3:coil-svg:${libs.versions.coil.get()}") {
                exclude(group = "org.jetbrains.skiko", module = "skiko")
            }
            implementation(libs.kyant.backdrop)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.materialRipple)
            implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.compottie.lite)
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            implementation(libs.androidx.savedstate)
            implementation(libs.androidx.savedstate.compose)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.ktor.http)
            implementation(libs.kotlinx.datetime)
            implementation(libs.kotlinx.atomicfu)
            implementation(libs.kmpalette.core)
            implementation(libs.androidx.navigation3.ui)
            implementation(libs.kermit)
            implementation(libs.supabase.postgrest)
            implementation(libs.supabase.auth)
            implementation(libs.supabase.functions)
            implementation(libs.supabase.storage)
            implementation(libs.supabase.realtime)
            implementation(libs.reorderable)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:${libs.versions.kotlinx.coroutines.get()}")
            implementation("io.ktor:ktor-client-mock:${libs.versions.ktor.get()}")
        }
    }
}

// Android qualification only. Leave the normal KMP source graph intact unless
// explicitly testing the pinned Compose generator in an Android build.
val stringLayouts = providers.gradleProperty("nuvio.android.stringLayouts").orElse("false").get()
if (stringLayouts != "false") {
    require(stringLayouts in setOf("true", "indexed", "packed")) {
        "Use false, true, indexed or packed for string layouts"
    }
    require(configuredAndroidDistribution != null) { "Select an Android distribution for string layout trials" }
    require(libs.versions.composeMultiplatform.get() == "1.13.0") { "Recheck the Compose accessor format" }
    val accessors = layout.buildDirectory.dir("generated/compose/resourceGenerator/kotlin/commonMainResourceAccessors")
    val outlined = tasks.register<OutlineStringLayoutsTask>("outlineAndroidStringLayouts") {
        dependsOn("generateResourceAccessorsForCommonMain")
        original.set(accessors)
        indexed.set(stringLayouts != "true")
        packed.set(stringLayouts == "packed")
        destination.set(layout.buildDirectory.dir("generated/nuvio/layoutAccessors"))
    }
    kotlin.sourceSets.named("commonMain").configure {
        // KGP also consumes directory roots directly. A file exclusion here
        // would leave duplicate declarations in the Android compilation.
        val originalRoot = accessors.get().asFile.absoluteFile.normalize()
        val roots = kotlin.srcDirs.map { it.absoluteFile.normalize() }
        require(roots.count { it == originalRoot } == 1) { "Unexpected Compose source roots" }
        val producers = kotlin.sourceDirectories.buildDependencies.getDependencies(null)
        val retained = project.files(roots - originalRoot).builtBy(producers)
        kotlin.setSrcDirs(listOf(retained, outlined.flatMap { it.destination }))
        if (stringLayouts == "packed") kotlin.srcDir("src/packedStrings/kotlin")
        check(originalRoot !in kotlin.srcDirs.map { it.absoluteFile.normalize() })
    }
}

// No normal host/APK build creates this research task or changes testNamespace.
if (providers.gradleProperty("nuvio.heroWindowEvidence").orNull == "true") {
    extensions.configure<KotlinMultiplatformAndroidComponentsExtension> {
        onVariants(selector().all()) { variant ->
            val device = variant.deviceTests.values.singleOrNull()
                ?: error("HOLD: expected exactly one nested KMP device-test component")
            // The pinned implementation's provider is derived from testNamespace,
            // so this fails during the cheap dry-run rather than after compilation.
            check(device.applicationId.get() == "com.nuvio.herooptics.research") {
                "HOLD: KMP device-test applicationId is ${device.applicationId.get()}"
            }
            logger.lifecycle("HERO-HARDWARE CHECKPOINT AGP-device-provider applicationId=${device.applicationId.get()} component=${device.name}")
            tasks.register<PrepareHeroHardwareDeviceManifestTask>("prepareHeroHardwareDeviceManifest") {
                mergedManifest.set(device.artifacts.get(SingleArtifact.MERGED_MANIFEST))
                evidenceFile.set(layout.buildDirectory.file("hero-hardware-merged-manifest.xml"))
                outputs.upToDateWhen { false }
            }
            tasks.register<LocateHeroHardwareDeviceApkTask>("locateHeroHardwareDeviceApk") {
                apkDirectory.set(device.artifacts.get(SingleArtifact.APK))
                artifactsLoader.set(device.artifacts.getBuiltArtifactsLoader())
                expectedComponentName.set(device.name)
                expectedApplicationId.set(device.applicationId)
                reportFile.set(layout.buildDirectory.file("hero-hardware-apk-location.txt"))
                // Always inspect the current producer; no cached admission report.
                outputs.upToDateWhen { false }
            }
        }
    }
}

// Robolectric's runtime SDK downloader bypasses Gradle's Maven repository configuration.
// Pin only the Android host-test worker to the EU Maven Central mirror so the
// android-all-instrumented runtime is not fetched from the rate-limited repo1 endpoint.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    if (name == "testAndroidHostTest") {
        systemProperty(
            "robolectric.dependency.repo.url",
            "https://maven-central-eu.storage-download.googleapis.com/maven2/",
        )
        systemProperty("robolectric.dependency.repo.id", "google-maven-central-eu")
    }
}

val bootIosTestSimulator = tasks.register<Exec>("bootIosTestSimulator") {
    val device = tasks.named<KotlinNativeSimulatorTest>("iosSimulatorArm64Test").flatMap { it.device }
    commandLine("xcrun", "simctl", "boot")
    argumentProviders.add(CommandLineArgumentProvider { listOf(device.get()) })
    isIgnoreExitValue = true
}

tasks.withType<KotlinNativeSimulatorTest>().configureEach {
    standalone.set(false)
    dependsOn(bootIosTestSimulator)
}

configurations.matching { it.name == "iosMainImplementation" }.configureEach {
    project.dependencies.add(name, libs.ktor.client.darwin)
}

