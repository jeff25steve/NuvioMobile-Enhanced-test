import com.nuvio.build.GenerateAppVersionAbiStub
import com.nuvio.build.GenerateAppVersionBackend
import com.nuvio.build.GenerateDistributionPolicyBackend
import com.nuvio.build.resolvePolicySourceDistribution
import com.nuvio.build.GenerateIosAppVersion
import com.nuvio.build.GenerateIosRuntimeConfigs
import com.nuvio.build.GenerateRuntimeConfigAbiStub
import com.nuvio.build.GenerateRuntimeConfigBackend
import com.nuvio.build.OutlineStringLayoutsTask
import com.nuvio.build.RuntimeCacheFeatures
import com.nuvio.build.isPublicNativeRuntimePhase
import com.nuvio.build.WriteLegacyBenchmarkHostDistributions
import com.nuvio.build.resolveAppVersion
import com.nuvio.build.readRuntimeBuildProperties
import com.nuvio.build.selectRuntimeConfigPhase
import com.nuvio.build.validatePublicNativeDistributions
import com.nuvio.build.validateProducerDistributions
import com.nuvio.build.validateRuntimeBuildRequest
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.process.CommandLineArgumentProvider
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.TestExecutable
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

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

val githubActionsRuntime = System.getenv("GITHUB_ACTIONS") == "true"
val runtimeConfigPhase = selectRuntimeConfigPhase(providers.gradleProperty("nuvio.runtimeConfig.phase").orNull, githubActionsRuntime)
validateRuntimeBuildRequest(runtimeConfigPhase, githubActionsRuntime, gradle.startParameter.taskNames)
objects.newInstance(RuntimeCacheFeatures::class.java).validate(
    runtimeConfigPhase, gradle.startParameter.isBuildCacheEnabled,
)
if (isPublicNativeRuntimePhase(runtimeConfigPhase)) {
    validatePublicNativeDistributions(
        runtimeConfigPhase,
        providers.gradleProperty("nuvio.android.distribution").orNull,
        providers.gradleProperty("nuvio.ios.distribution").orNull,
    )
}
if (runtimeConfigPhase == "producer") {
    validateProducerDistributions(
        providers.gradleProperty("nuvio.android.distribution").orNull,
        providers.gradleProperty("nuvio.ios.distribution").orNull,
    )
}
val supabaseProps = readRuntimeBuildProperties(
    runtimeConfigPhase, rootProject.file("local.properties"), githubActionsRuntime,
    System::getenv, { System.getenv().keys },
)
val appVersionConfigFile = rootProject.file("iosApp/Configuration/Version.xcconfig")
val releaseAppVersion = resolveAppVersion(
    appVersionConfigFile,
    providers.gradleProperty("nuvio.app.versionName").orNull,
)
val releaseAppVersionName = releaseAppVersion.name
val iosReleaseDisabledPhases = providers.gradleProperty("nuvio.ios.releaseDisablePhases").orNull
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
val releaseAppVersionCode = releaseAppVersion.code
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
// Stable declarations are tracked sources. Private iOS actuals have a separate
// root; neither the retired common generator nor its old files are compiled.
val generatedIosRuntimeConfigDir = layout.buildDirectory.dir("generated/runtime-config-abi-v1/ios-kotlin")
val generateRuntimeConfigAbiStub = tasks.register<GenerateRuntimeConfigAbiStub>("generateRuntimeConfigAbiStub") {
    outputJar.set(layout.buildDirectory.file("generated/runtime-config-abi-v1/stub/backend.jar"))
}
val generateHostRuntimeConfigBackend = tasks.register<GenerateRuntimeConfigBackend>("generateHostRuntimeConfigBackend") {
    privateBuildRoot.set(layout.buildDirectory)
    localPropertiesFile.set(rootProject.layout.projectDirectory.file("local.properties"))
    phase.set(runtimeConfigPhase)
    role.set("host")
    outputJar.set(layout.buildDirectory.file("generated/runtime-config-abi-v1/host/backend.jar"))
}
val generateIosRuntimeConfigs = tasks.register<GenerateIosRuntimeConfigs>("generateIosRuntimeConfigs") {
    privateBuildRoot.set(layout.buildDirectory)
    localPropertiesFile.set(rootProject.layout.projectDirectory.file("local.properties"))
    phase.set(runtimeConfigPhase)
    role.set("ios")
    outputDir.set(generatedIosRuntimeConfigDir)
}
val generatedIosAppVersionDir = layout.buildDirectory.dir("generated/app-version-abi/ios-kotlin")
val generateAppVersionAbiStub = tasks.register<GenerateAppVersionAbiStub>("generateAppVersionAbiStub") {
    outputJar.set(layout.buildDirectory.file("generated/app-version-abi/stub/backend.jar"))
}
val generateHostAppVersionBackend = tasks.register<GenerateAppVersionBackend>("generateHostAppVersionBackend") {
    versionName.set(releaseAppVersionName)
    versionCode.set(releaseAppVersionCode)
    outputJar.set(layout.buildDirectory.file("generated/app-version-abi/host/backend.jar"))
}
val generateIosAppVersion = tasks.register<GenerateIosAppVersion>("generateIosAppVersion") {
    versionName.set(releaseAppVersionName)
    versionCode.set(releaseAppVersionCode)
    outputFile.set(generatedIosAppVersionDir.map {
        it.file("com/nuvio/app/core/build/AppVersionConfig.kt")
    })
}
val configuredAndroidDistribution = providers.gradleProperty("nuvio.android.distribution").orNull
    ?: supabaseProps.getProperty("NUVIO_ANDROID_DISTRIBUTION")
val androidDistribution = resolvePolicySourceDistribution(configuredAndroidDistribution, gradle.startParameter.taskNames)
val androidDistributionSourceDir = if (androidDistribution == "full") {
    "src/androidFull/kotlin"
} else {
    "src/androidPlaystore/kotlin"
}

// Compiler-visible policy is identical for both Android distributions.
val generateDistributionPolicyAbiStub = tasks.register<GenerateDistributionPolicyBackend>("generateDistributionPolicyAbiStub") {
    role.set("stub")
    outputJar.set(layout.buildDirectory.file("generated/distribution-policy-abi/stub/backend.jar"))
}
val generateHostDistributionPolicyBackend = tasks.register<GenerateDistributionPolicyBackend>("generateHostDistributionPolicyBackend") {
    role.set(androidDistribution)
    outputJar.set(layout.buildDirectory.file("generated/distribution-policy-abi/host/$androidDistribution/backend.jar"))
}


// The legacy branch runner previously selected host distributions through these
// exact resolvers with no explicit distribution task arguments. Emit only the
// validated normalized labels so its separate synthetic host retains coverage.
tasks.register<WriteLegacyBenchmarkHostDistributions>("writeLegacyBenchmarkHostDistributions") {
    phase.set(runtimeConfigPhase)
    privateBuildRoot.set(layout.buildDirectory)
    selectedAndroidDistribution.set(androidDistribution)
    selectedIosDistribution.set(iosDistribution)
    outputFile.set(layout.buildDirectory.file("runtime-config-abi-v1/legacy-host-distributions.txt"))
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
                defaultSourceSet.kotlin.srcDir(rootProject.file("distribution-full/src/sharedMain/kotlin"))
            }
            defaultSourceSet.kotlin.srcDir(project.file(iosDistributionSourceDir))
            defaultSourceSet.kotlin.srcDir(files(generatedIosAppVersionDir).builtBy(generateIosAppVersion))
            defaultSourceSet.kotlin.srcDir(files(generatedIosRuntimeConfigDir).builtBy(generateIosRuntimeConfigs))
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
        val commonMain = getByName("commonMain")
        androidMain {
            kotlin.srcDir(project.file(androidDistributionSourceDir))
            if (androidDistribution == "full") {
                kotlin.srcDir(fullCommonSourceDir)
            }

            dependencies {
                compileOnly(files(generateAppVersionAbiStub.flatMap { it.outputJar }).builtBy(generateAppVersionAbiStub))
                compileOnly(files(generateDistributionPolicyAbiStub.flatMap { it.outputJar }).builtBy(generateDistributionPolicyAbiStub))
                compileOnly(project(mapOf("path" to ":distribution-contracts", "configuration" to "distributionSelectorAbi")))
                compileOnly(files(generateRuntimeConfigAbiStub.flatMap { it.outputJar }).builtBy(generateRuntimeConfigAbiStub))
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
                runtimeOnly(files(generateHostAppVersionBackend.flatMap { it.outputJar }).builtBy(generateHostAppVersionBackend))
                runtimeOnly(files(generateHostDistributionPolicyBackend.flatMap { it.outputJar }).builtBy(generateHostDistributionPolicyBackend))
                runtimeOnly(project(if (androidDistribution == "full") ":distribution-full" else ":distribution-store"))
                runtimeOnly(files(generateHostRuntimeConfigBackend.flatMap { it.outputJar }).builtBy(generateHostRuntimeConfigBackend))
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
        commonMain.dependencies {
            api(project(":distribution-contracts"))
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

// Preserve the two moved Full trailer host test classes whenever this role is selected.
if (androidDistribution == "full") {
    tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
        if (name == "testAndroidHostTest") dependsOn(":distribution-full:testAndroidHostTest")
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

// Robolectric's runtime SDK downloader bypasses Gradle's Maven repository configuration.
// Pin only the Android host-test worker to the EU Maven Central mirror so the
// android-all-instrumented runtime is not fetched from the rate-limited repo1 endpoint.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    if (name == "testAndroidHostTest") {
        // Test-only expected pair; never in the Android main compilation.
        systemProperty("nuvio.test.runtimeConfigPhase", runtimeConfigPhase)
        systemProperty("nuvio.test.appVersionName", releaseAppVersionName)
        systemProperty("nuvio.test.appVersionCode", releaseAppVersionCode.toString())
        systemProperty("nuvio.test.androidDistribution", androidDistribution)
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

