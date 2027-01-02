import com.nuvio.build.GenerateAppVersionBackend
import com.nuvio.build.GenerateDistributionPolicyBackend
import com.nuvio.build.resolvePolicySourceDistribution
import com.nuvio.build.policyVariantEnabled
import com.nuvio.build.GenerateRuntimeConfigBackend
import com.nuvio.build.RuntimeCacheFeatures
import com.nuvio.build.isPublicNativeRuntimePhase
import com.nuvio.build.resolveAppVersion
import com.nuvio.build.readRuntimeBuildProperties
import com.nuvio.build.resetRustAndroidJniOutput
import com.nuvio.build.selectNativeRustAbis
import com.nuvio.build.selectRuntimeConfigPhase
import com.nuvio.build.validatePublicNativeDistributions
import com.nuvio.build.validateProducerDistributions
import com.nuvio.build.validateRuntimeBuildRequest
import com.nuvio.build.validateRustAndroidJniOutputs
import java.util.Properties
import javax.inject.Inject

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.baselineProfile)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.sentry.android.gradle)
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
val localProps = if (runtimeConfigPhase == "private-selector") {
    // The selector only needs composeApp's actual distribution resolver.
    // Avoid reading signing configuration if this project is configured.
    Properties()
} else {
    readRuntimeBuildProperties(
        runtimeConfigPhase, rootProject.file("local.properties"), githubActionsRuntime,
        System::getenv, { System.getenv().keys },
    )
}
val releaseStoreFile = localProps.getProperty("NUVIO_RELEASE_STORE_FILE")?.takeIf { it.isNotBlank() }
val releaseStorePassword = localProps.getProperty("NUVIO_RELEASE_STORE_PASSWORD")?.takeIf { it.isNotBlank() }
val releaseKeyAlias = localProps.getProperty("NUVIO_RELEASE_KEY_ALIAS")?.takeIf { it.isNotBlank() }
val releaseKeyPassword = localProps.getProperty("NUVIO_RELEASE_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
val releaseKeystore = releaseStoreFile?.let(rootProject::file)
fun envOrLocalProperty(key: String): String? =
    if (runtimeConfigPhase in setOf("producer", "host-synthetic", "private-selector") ||
        isPublicNativeRuntimePhase(runtimeConfigPhase)) null
    else providers.environmentVariable(key).orNull?.trim()?.takeIf { it.isNotBlank() }
        ?: localProps.getProperty(key)?.trim()?.takeIf { it.isNotBlank() }

val sentryAuthToken = envOrLocalProperty("SENTRY_AUTH_TOKEN")
val sentryOrg = envOrLocalProperty("SENTRY_ORG")
val sentryProject = envOrLocalProperty("SENTRY_PROJECT")
val sentryMappingUploadEnabled = sentryAuthToken != null && sentryOrg != null && sentryProject != null
val appVersionConfigFile = rootProject.file("iosApp/Configuration/Version.xcconfig")
val releaseAppVersion = resolveAppVersion(
    appVersionConfigFile,
    providers.gradleProperty("nuvio.app.versionName").orNull,
)
val releaseAppVersionName = releaseAppVersion.name
val releaseAppVersionCode = releaseAppVersion.code
val generatePackageAppVersionBackend = tasks.register<GenerateAppVersionBackend>("generatePackageAppVersionBackend") {
    versionName.set(releaseAppVersionName)
    versionCode.set(releaseAppVersionCode)
    outputJar.set(layout.buildDirectory.file("generated/app-version-abi/package/backend.jar"))
}

// Each flavour packages only its own public distribution policy backend.
val generateFullDistributionPolicyBackend = tasks.register<GenerateDistributionPolicyBackend>("generateFullDistributionPolicyBackend") {
    role.set("full")
    outputJar.set(layout.buildDirectory.file("generated/distribution-policy-abi/full/backend.jar"))
}
val generatePlaystoreDistributionPolicyBackend = tasks.register<GenerateDistributionPolicyBackend>("generatePlaystoreDistributionPolicyBackend") {
    role.set("playstore")
    outputJar.set(layout.buildDirectory.file("generated/distribution-policy-abi/playstore/backend.jar"))
}

val generatePackageRuntimeConfigBackend = tasks.register<GenerateRuntimeConfigBackend>("generatePackageRuntimeConfigBackend") {
    privateBuildRoot.set(layout.buildDirectory)
    localPropertiesFile.set(rootProject.layout.projectDirectory.file("local.properties"))
    phase.set(runtimeConfigPhase)
    role.set("package")
    outputJar.set(layout.buildDirectory.file("generated/runtime-config-abi-v1/package/backend.jar"))
}
val androidPolicyDistribution = resolvePolicySourceDistribution(
    providers.gradleProperty("nuvio.android.distribution").orNull ?: localProps.getProperty("NUVIO_ANDROID_DISTRIBUTION"),
    gradle.startParameter.taskNames,
)
val requestedTaskNames = gradle.startParameter.taskNames.map { it.substringAfterLast(':') }
// ABI splits are for installable production release outputs only. AndroidX's
// benchmarkRelease and nonMinifiedRelease variants are profiling/test builds;
// keep them universal so Macrobenchmark installs the same artifact on each device.
val buildsReleaseApks = requestedTaskNames.any {
    it.startsWith("assemble", ignoreCase = true) &&
        it.endsWith("Release", ignoreCase = true) &&
        !it.contains("BenchmarkRelease", ignoreCase = true) &&
        !it.contains("NonMinifiedRelease", ignoreCase = true)
}
// The phone-only startup benchmark targets the user's arm64 Android handset.
// Keep production release APK generation multi-ABI, but avoid shipping four
// copies of every native library in each temporary profiling APK.
val buildsArm64BenchmarkApks = requestedTaskNames.any {
    it.startsWith("assemble", ignoreCase = true) &&
        (it.contains("BenchmarkRelease", ignoreCase = true) ||
            it.contains("NonMinifiedRelease", ignoreCase = true))
}

android {
    namespace = "com.nuvio.android"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    compileSdkMinor = libs.versions.android.compileSdkMinor.get().toInt()
    ndkVersion = libs.versions.android.ndk.get()

    signingConfigs {
        create("release") {
            if (releaseKeystore != null && releaseStorePassword != null && releaseKeyAlias != null && releaseKeyPassword != null) {
                storeFile = releaseKeystore
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    defaultConfig {
        applicationId = "com.nuvio.media"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = releaseAppVersionCode
        versionName = releaseAppVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // A non-sensitive packaging value, not a shared Kotlin compiler input.
        manifestPlaceholders["nuvioSentryEnvironment"] = "production"
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("full") {
            dimension = "distribution"
        }
        create("playstore") {
            dimension = "distribution"
        }
    }

    sourceSets.getByName("full") {
        manifest.srcFile("src/full/AndroidManifest.xml")
        jniLibs.directories.add("../composeApp/src/full/jniLibs")
    }

    sourceSets.getByName("androidTest").assets.directories.add("../testFixtures")

    // The verified Usenet engine executable and its license notices.
    sourceSets.getByName("main") {
        jniLibs.directories.add("build/generated/usenet/jniLibs")
        assets.directories.add("../native/usenet/licenses")
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            useLegacyPackaging = true
            // Preserve the published binary bytes for the runtime checksum verification.
            keepDebugSymbols += "**/libnuvio_usenet.so"
            // Sherpa's JNI C API is supplied by the app's single pinned runtime AAR.
            excludes += listOf("lib/*/libsherpa-onnx-c-api.so", "lib/*/libsherpa-onnx-cxx-api.so")
            pickFirsts += listOf(
                "lib/*/libc++_shared.so",
                "lib/*/libavcodec.so",
                "lib/*/libavutil.so",
                "lib/*/libswscale.so",
                "lib/*/libswresample.so"
            )
        }
    }

    androidResources {
        noCompress += "cvr"
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // Production release builds retain all supported ABIs. The phone-only
    // benchmark variants are arm64-v8a APKs to keep the on-device bundle small.
    splits {
        abi {
            isEnable = buildsReleaseApks || buildsArm64BenchmarkApks
            reset()
            when {
                buildsReleaseApks -> include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
                buildsArm64BenchmarkApks -> include("arm64-v8a")
            }
            isUniversalApk = false
        }
    }

    buildTypes {
        getByName("debug") {
            manifestPlaceholders["nuvioSentryEnvironment"] = "debug"
        }
        getByName("release") {
            val minifyRelease = providers.gradleProperty("releaseMinifyEnabled")
                .map(String::toBooleanStrict)
                .getOrElse(true)
            isMinifyEnabled = minifyRelease
            isShrinkResources = minifyRelease
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "../composeApp/proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("release")
            ndk {
                debugSymbolLevel = "FULL"
            }
        }

        // Keep profiling installs isolated from the production app ID. This is
        // essential because these variants use a temporary debug signing key.
        // The same suffix on both build types lets profile capture and Macrobenchmark
        // upgrade the same app install without losing its signed-in test state.
        create("benchmarkRelease") {
            // Existing custom build types are not given the plugin's default R8 settings.
            // Inherit release inputs, then explicitly retain the optimized benchmark contract.
            initWith(getByName("release"))
            manifestPlaceholders["nuvioSentryEnvironment"] = "benchmark"
            isMinifyEnabled = true
            isShrinkResources = true
            applicationIdSuffix = ".benchmark"
            signingConfig = signingConfigs.getByName("debug")
        }
        create("nonMinifiedRelease") {
            // The Baseline Profile plugin overrides minification off for this profile-capture type.
            // Inherit release dependencies, ProGuard files and common build configuration first.
            initWith(getByName("release"))
            manifestPlaceholders["nuvioSentryEnvironment"] = "production"
            applicationIdSuffix = ".benchmark"
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

@CacheableTask
abstract class CargoNdkBuild @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:Internal
    abstract val workspace: DirectoryProperty

    @get:Internal
    abstract val cargoExecutable: Property<String>

    // A native library's bytes depend on the compiler/tool wrappers and build flags as well as
    // source files and the NDK. Keep their identities in the Gradle up-to-date/build-cache key.
    @get:Input
    abstract val rustToolchainFingerprint: Property<String>

    // Cargo and rustup also read project/home configuration files that can change the compiler,
    // target linker, flags or profile without changing any environment variable.
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.ABSOLUTE)
    abstract val toolchainConfigurationFiles: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val crate: Property<String>

    @get:Input
    abstract val abis: ListProperty<String>

    @get:Input
    abstract val minSdk: Property<Int>

    @get:Internal
    abstract val ndk: DirectoryProperty

    @get:Input
    abstract val ndkVersion: Property<String>

    @get:OutputDirectory
    abstract val jniLibs: DirectoryProperty

    @TaskAction
    fun build() {
        val selectedNdk = ndk.get().asFile
        val selectedNdkVersion = ndkVersion.get()
        check(selectedNdk.name == selectedNdkVersion) {
            "Selected NDK directory ${selectedNdk.name} does not match configured NDK version ${selectedNdkVersion}."
        }
        val selectedNdkPath = selectedNdk.absolutePath
        val out = jniLibs.get().asFile
        resetRustAndroidJniOutput(out)
        exec.exec {
            workingDir = workspace.get().asFile
            environment("ANDROID_NDK_HOME", selectedNdkPath)
            environment("ANDROID_NDK_ROOT", selectedNdkPath)
            commandLine(
                listOf(cargoExecutable.get(), "ndk", "--platform", minSdk.get().toString()) +
                    abis.get().flatMap { listOf("-t", it) } +
                    // The checked-in Cargo.lock is a declared task input. Do not let Cargo
                    // rewrite dependency resolution while producing cacheable native outputs.
                    listOf("-o", out.path, "build", "--release", "-p", crate.get(), "--locked"),
            )
        }
        // Validate the generated native payload before this cacheable task succeeds.
        validateRustAndroidJniOutputs(out, abis.get())
    }
}

val native = rootProject.layout.projectDirectory.dir("native")
val cargoHomeDirectory = providers.environmentVariable("CARGO_HOME").orNull?.let(::File)
    ?: File(System.getProperty("user.home"), ".cargo")
val cargoExecutablePath = run {
    val name = if (System.getProperty("os.name").startsWith("Windows")) "cargo.exe" else "cargo"
    File(cargoHomeDirectory, "bin/$name").takeIf { it.exists() }?.path ?: "cargo"
}
// Cargo and rustup walk from the native workspace through every parent directory.
val cargoProjectDirectories = generateSequence(native.asFile) { it.parentFile }.toList()
val cargoToolchainConfigurationFiles = buildList {
    add(File(cargoHomeDirectory, "config"))
    add(File(cargoHomeDirectory, "config.toml"))
    cargoProjectDirectories.forEach { directory ->
        add(File(directory, ".cargo/config"))
        add(File(directory, ".cargo/config.toml"))
        add(File(directory, "rust-toolchain"))
        add(File(directory, "rust-toolchain.toml"))
    }
}
val rustCompilerExecutable = providers.environmentVariable("CARGO_BUILD_RUSTC")
    .orElse(providers.environmentVariable("RUSTC"))
    .getOrElse("rustc")
val rustcVersion = providers.exec {
    // Match the directory used by CargoNdkBuild so rustup sees the same native workspace
    // rust-toolchain.toml when resolving the compiler version.
    workingDir = native.asFile
    commandLine(rustCompilerExecutable, "--version", "--verbose")
}.standardOutput.asText
val cargoVersion = providers.exec {
    commandLine(cargoExecutablePath, "--version")
}.standardOutput.asText
val cargoNdkVersion = providers.exec {
    commandLine(cargoExecutablePath, "ndk", "--version")
}.standardOutput.asText
val rustBuildEnvironmentNames = listOf(
    "CARGO_HOME",
    "CARGO_BUILD_RUSTC",
    "CARGO_BUILD_RUSTC_WRAPPER",
    "CARGO_BUILD_RUSTC_WORKSPACE_WRAPPER",
    "CARGO_BUILD_TARGET",
    "CARGO_BUILD_RUSTFLAGS",
    "CARGO_ENCODED_RUSTFLAGS",
    "CARGO_INCREMENTAL",
    "CARGO_NDK_TARGET",
    "CARGO_NDK_PLATFORM",
    "CARGO_PROFILE_RELEASE_OPT_LEVEL",
    "CARGO_PROFILE_RELEASE_LTO",
    "CARGO_PROFILE_RELEASE_CODEGEN_UNITS",
    "CARGO_PROFILE_RELEASE_DEBUG",
    "CARGO_PROFILE_RELEASE_PANIC",
    "CARGO_PROFILE_RELEASE_STRIP",
    "RUSTUP_TOOLCHAIN",
    "RUSTC",
    "RUSTC_WRAPPER",
    "RUSTC_WORKSPACE_WRAPPER",
    "RUSTFLAGS",
    "CC",
    "CXX",
    "AR",
    "CFLAGS",
    "CXXFLAGS",
    "CPPFLAGS",
    "BINDGEN_EXTRA_CLANG_ARGS",
    "LIBCLANG_PATH",
)
val rustBuildEnvironmentProviders = rustBuildEnvironmentNames.associateWith { name ->
    providers.environmentVariable(name).orElse("")
}
val rustBuildEnvironmentPrefixProviders = listOf(
    "CARGO_BUILD_",
    "CARGO_NDK_",
    "CARGO_PROFILE_RELEASE_",
    "CARGO_TARGET_",
    "RUSTC_",
    "RUSTUP_",
    "CC_",
    "CXX_",
    "AR_",
    "CFLAGS_",
    "CXXFLAGS_",
    "CPPFLAGS_",
    "BINDGEN_",
    "LIBCLANG_",
).map { prefix ->
    providers.environmentVariablesPrefixedBy(prefix)
}
val rustToolchainFingerprintProvider = providers.provider {
    val environmentValues = linkedMapOf<String, String>()
    rustBuildEnvironmentProviders.forEach { (name, value) ->
        environmentValues[name] = value.get()
    }
    rustBuildEnvironmentPrefixProviders.forEach { environmentProvider ->
        environmentValues.putAll(environmentProvider.get())
    }
    val environment = environmentValues.toSortedMap()
        .entries
        .joinToString("\n") { (name, value) -> "$name=$value" }
    listOf(
        "rustc=${rustcVersion.get().trim()}",
        "cargo=${cargoVersion.get().trim()}",
        "cargo-ndk=${cargoNdkVersion.get().trim()}",
        "environment:\n$environment",
    ).joinToString("\n")
}
val rust = tasks.register<CargoNdkBuild>("buildRust") {
    workspace = native
    cargoExecutable.set(cargoExecutablePath)
    rustToolchainFingerprint.set(rustToolchainFingerprintProvider)
    toolchainConfigurationFiles.from(cargoToolchainConfigurationFiles)
    // The Go engine has separate inputs and verified outputs in usenet/android.gradle.kts.
    // Downloading its ABI binaries must not invalidate the Cargo workspace.
    sources.from(fileTree(native) { exclude("target/**", "usenet/**", "**/*.md") })
    crate = "aiostreams-native-android"
    abis = selectNativeRustAbis(runtimeConfigPhase, buildsArm64BenchmarkApks)
    minSdk = libs.versions.android.minSdk.get().toInt()
    ndkVersion = androidComponents.sdkComponents.ndkDirectory.map { it.asFile.name }
    ndk = androidComponents.sdkComponents.ndkDirectory
    jniLibs = layout.buildDirectory.dir("cargo/jniLibs")
}

// Native Usenet binaries are downloaded and checksum-verified from the pinned release.
extra["usenetSdkDirectory"] = androidComponents.sdkComponents.sdkDirectory.get().asFile.absolutePath
extra["usenetNdkVersion"] = android.ndkVersion
apply(from = rootProject.file("native/usenet/android.gradle.kts"))

androidComponents {
    beforeVariants(selector().all()) { variant ->
        // Until all shared source boundaries are neutral, only the matching
        // physical app flavour may be built, even through aggregate/alias tasks.
        if (!policyVariantEnabled(androidPolicyDistribution, variant.productFlavors)) {
            variant.enable = false
        }
    }
    onVariants(selector().withBuildType("debug")) { variant ->
        variant.applicationId.set("com.nuviodebug.com")
    }
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(rust, CargoNdkBuild::jniLibs)
    }
}

baselineProfile {
    mergeIntoMain = false
    saveInSrc = true
    automaticGenerationDuringBuild = false
}

sentry {
    includeProguardMapping.set(true)
    autoUploadProguardMapping.set(sentryMappingUploadEnabled)
    uploadNativeSymbols.set(false)
    autoUploadNativeSymbols.set(false)
    includeNativeSources.set(false)
    includeSourceContext.set(false)
    autoUploadSourceContext.set(false)
    includeDependenciesReport.set(false)
    telemetry.set(false)
    sentryAuthToken?.let(authToken::set)
    sentryOrg?.let(org::set)
    sentryProject?.let(projectName::set)
    ignoredBuildTypes.set(setOf("debug"))
    autoInstallation {
        enabled.set(false)
    }
    tracingInstrumentation {
        enabled.set(false)
    }
    runtimeOptimizations {
        enabled.set(true)
    }
}

dependencies {
    implementation(project(":composeApp"))
    add("fullRuntimeOnly", project(":distribution-full"))
    add("playstoreRuntimeOnly", project(":distribution-store"))
    runtimeOnly(files(generatePackageAppVersionBackend.flatMap { it.outputJar }).builtBy(generatePackageAppVersionBackend))
    add("fullRuntimeOnly", files(generateFullDistributionPolicyBackend.flatMap { it.outputJar }).builtBy(generateFullDistributionPolicyBackend))
    add("playstoreRuntimeOnly", files(generatePlaystoreDistributionPolicyBackend.flatMap { it.outputJar }).builtBy(generatePlaystoreDistributionPolicyBackend))
    runtimeOnly(files(generatePackageRuntimeConfigBackend.flatMap { it.outputJar }).builtBy(generatePackageRuntimeConfigBackend))
    baselineProfile(project(":baselineProfile"))
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.appcompat)
    implementation(libs.compose.runtime)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    debugImplementation(libs.compose.uiTooling)
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation(libs.androidx.testExt.junit)
    androidTestImplementation(libs.androidx.activity.compose)
    androidTestImplementation(libs.compose.foundation)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4:${libs.versions.composeLibraries.get()}")
    debugImplementation("androidx.compose.ui:ui-test-manifest:${libs.versions.composeLibraries.get()}")
}
