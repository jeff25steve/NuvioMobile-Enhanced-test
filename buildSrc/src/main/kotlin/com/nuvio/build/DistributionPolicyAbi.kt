package com.nuvio.build

import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File

internal const val DISTRIBUTION_POLICY_BACKEND_CLASS =
    "com/nuvio/app/core/build/abi/DistributionPolicyBackend.class"

private data class PolicyMethod(val name: String, val type: String, val full: String, val playstore: String)

// Only public, immutable distribution policy. Do not mix with runtime configuration.
private val methods = listOf(
    PolicyMethod("pluginsEnabled", "boolean", "true", "false"),
    PolicyMethod("supportersContributorsPageEnabled", "boolean", "true", "true"),
    PolicyMethod("donationActionsEnabled", "boolean", "true", "false"),
    PolicyMethod("donationProgressEnabled", "boolean", "false", "true"),
    PolicyMethod("accountDeletionEnabled", "boolean", "false", "true"),
    PolicyMethod("personalMediaAddonCopyEnabled", "boolean", "false", "false"),
    PolicyMethod("p2pEnabled", "boolean", "true", "true"),
    PolicyMethod("usenetEnabled", "boolean", "true", "true"),
    PolicyMethod("trailerPlaybackMode", "String", "\"IN_APP\"", "\"IN_APP\""),
    PolicyMethod("youTubeTrailerPlaybackEnabled", "boolean", "true", "false"),
    PolicyMethod("heroTrailerPlaybackSupported", "boolean", "true", "true"),
    PolicyMethod("inAppUpdaterEnabled", "boolean", "true", "false"),
    PolicyMethod("imdbRatingLogoEnabled", "boolean", "true", "false"),
    PolicyMethod("mediaPlaybackForegroundServiceEnabled", "boolean", "true", "false"),
    PolicyMethod("downloadForegroundServiceEnabled", "boolean", "true", "false"),
    PolicyMethod("customServerConnectionsEnabled", "boolean", "true", "false"),
)

fun resolvePolicySourceDistribution(configured: String?, taskNames: List<String>): String {
    val requestedTasks = taskNames.map { it.substringAfterLast(':').lowercase() }
    val requestedDistributions = requestedTasks.mapNotNull { name ->
        when {
            "playstore" in name -> "playstore"
            "full" in name -> "full"
            else -> null
        }
    }.toSet()
    require(requestedDistributions.size <= 1) {
        "Build Android full and playstore distributions separately."
    }
    val aggregate = requestedTasks.any {
        it == "build" || it.startsWith("assemble") || it.startsWith("bundle")
    } && requestedDistributions.isEmpty()
    require(configured != null || !aggregate) {
        "Set -Pnuvio.android.distribution=full|playstore for aggregate Android assemble/bundle tasks."
    }
    val selected = (configured ?: requestedDistributions.singleOrNull() ?: "playstore").trim().lowercase()
    validatePolicyPackageDistribution(requestedDistributions, selected)
    return selected
}

// The actual AGP variant dimension is authoritative for packaging, including
// aggregate tasks and aliases whose requested task names reveal no flavour.
fun policyVariantEnabled(selected: String, productFlavors: List<Pair<String, String>>): Boolean {
    validatePolicyPackageDistribution(emptySet(), selected)
    val actual = productFlavors.filter { it.first == "distribution" }
    require(actual.size == 1 && actual.single().second in setOf("full", "playstore")) {
        "Expected exactly one known Android distribution dimension."
    }
    return actual.single().second == selected
}

fun validatePolicyPackageDistribution(requested: Set<String>, selected: String) {
    require(selected in setOf("full", "playstore")) { "Invalid selected Android source distribution" }
    require(requested.isEmpty() || requested == setOf(selected)) {
        "Requested Android package flavour does not match nuvio.android.distribution."
    }
}

internal fun distributionPolicyBackendSource(role: String): String {
    require(role in setOf("stub", "full", "playstore")) { "Unknown distribution policy ABI role" }
    val declarations = methods.joinToString("\n") { method ->
        val body = when (role) {
            "stub" -> """throw new AssertionError("compile-only DistributionPolicy ABI reached runtime");"""
            "full" -> "return ${method.full};"
            else -> "return ${method.playstore};"
        }
        "    public static ${method.type} ${method.name}() { $body }"
    }
    return """
        |package com.nuvio.app.core.build.abi;
        |public final class DistributionPolicyBackend {
        |    private DistributionPolicyBackend() {}
        |$declarations
        |}
        |""".trimMargin()
}

internal fun writeDistributionPolicyBackendJar(role: String, output: File, temporaryDirectory: File) {
    writeJavaAbiJar(distributionPolicyBackendSource(role), DISTRIBUTION_POLICY_BACKEND_CLASS, output, temporaryDirectory)
}

@DisableCachingByDefault(because = "Small deterministic public distribution policy backend")
abstract class GenerateDistributionPolicyBackend : DefaultTask() {
    @get:Input
    val compilerIdentity: String
        get() = "${System.getProperty("java.vendor")}:${System.getProperty("java.runtime.version")}"

    @get:Input
    abstract val role: Property<String>

    @get:OutputFile
    abstract val outputJar: RegularFileProperty

    @TaskAction
    fun generate() = writeDistributionPolicyBackendJar(role.get(), outputJar.get().asFile, temporaryDir)
}
