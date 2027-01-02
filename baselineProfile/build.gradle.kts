import com.nuvio.build.policyVariantEnabled
import com.nuvio.build.readRuntimeBuildProperties
import com.nuvio.build.resolvePolicySourceDistribution
import com.nuvio.build.selectRuntimeConfigPhase

plugins {
    alias(libs.plugins.androidTest)
    alias(libs.plugins.baselineProfile)
}

// Match the actual selected source distribution, including aggregate and alias tasks.
// The RuntimeConfig role helper enforces public/private property admission.
val githubActionsRuntime = System.getenv("GITHUB_ACTIONS") == "true"
val runtimeConfigPhase = selectRuntimeConfigPhase(
    providers.gradleProperty("nuvio.runtimeConfig.phase").orNull, githubActionsRuntime,
)
val configuredAndroidPolicyDistribution = providers.gradleProperty("nuvio.android.distribution").orNull
    ?: if (runtimeConfigPhase == "private-selector") null
    else readRuntimeBuildProperties(
        runtimeConfigPhase, rootProject.file("local.properties"), githubActionsRuntime,
        System::getenv, { System.getenv().keys },
    ).getProperty("NUVIO_ANDROID_DISTRIBUTION")
val androidPolicyDistribution = resolvePolicySourceDistribution(
    configuredAndroidPolicyDistribution, gradle.startParameter.taskNames,
)

androidComponents {
    beforeVariants(selector().all()) { variant ->
        // The target app has the same selected physical variant; do not
        // enable a producer for the other distribution or override existing disables.
        if (!policyVariantEnabled(androidPolicyDistribution, variant.productFlavors)) {
            variant.enable = false
        }
    }
}

android {
    namespace = "com.nuvio.android.baselineprofile"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    compileSdkMinor = libs.versions.android.compileSdkMinor.get().toInt()

    defaultConfig {
        // BaselineProfileRule requires API 28+ (rooted through API 32, or API 33+ without root).
        minSdk = maxOf(28, libs.versions.android.minSdk.get().toInt())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Keep producer variants aligned with the app so each distribution is profiled
    // against the exact matching application variant.
    flavorDimensions += "distribution"
    productFlavors {
        create("full") {
            dimension = "distribution"
        }
        create("playstore") {
            dimension = "distribution"
        }
    }

    targetProjectPath = ":androidApp"
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

dependencies {
    implementation(libs.androidx.benchmark.macro)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.test.core)
    implementation(libs.androidx.test.uiautomator)
    implementation(libs.androidx.testExt.junit)
    implementation(libs.junit)
}
