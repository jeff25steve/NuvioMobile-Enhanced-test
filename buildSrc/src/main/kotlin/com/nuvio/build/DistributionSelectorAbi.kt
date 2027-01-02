package com.nuvio.build

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File

internal const val DISTRIBUTION_SELECTOR_CLASS =
    "com/nuvio/app/features/trailer/DistributionTrailerSelector.class"

internal fun writeDistributionSelectorAbiJar(
    contractClasses: List<File>,
    output: File,
    temporaryDirectory: File,
) {
    // No distribution role, configuration values or credentials are inputs.
    val source = """
        |package com.nuvio.app.features.trailer;
        |public final class DistributionTrailerSelector {
        |    private DistributionTrailerSelector() {}
        |    public static TrailerPlaybackBackend backend() {
        |        throw new AssertionError("compile-only distribution selector reached runtime");
        |    }
        |}
        |""".trimMargin()
    require(contractClasses.isNotEmpty())
    writeJavaAbiJar(
        source, DISTRIBUTION_SELECTOR_CLASS, output, temporaryDirectory,
        publicCompileClasspath = contractClasses,
    )
}

@DisableCachingByDefault(because = "Tiny public ABI; local up-to-date reuse is sufficient")
abstract class GenerateDistributionSelectorAbi : DefaultTask() {
    @get:Classpath
    abstract val contractClasses: ConfigurableFileCollection

    @get:OutputFile
    abstract val outputJar: RegularFileProperty

    @TaskAction
    fun generate() = writeDistributionSelectorAbiJar(
        contractClasses.files.toList(), outputJar.get().asFile, temporaryDir,
    )
}
