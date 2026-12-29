package com.nuvio.build

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import javax.inject.Inject

@CacheableTask
abstract class OutlineStringLayoutsTask : DefaultTask() {
    @get:Input
    abstract val indexed: Property<Boolean>

    @get:Input
    abstract val packed: Property<Boolean>

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val original: DirectoryProperty

    @get:OutputDirectory
    abstract val destination: DirectoryProperty

    @get:Inject
    protected abstract val files: FileSystemOperations

    @TaskAction
    fun generate() {
        val input = original.get().asFile.canonicalFile
        val output = destination.get().asFile.canonicalFile
        require(!output.startsWith(input) && !input.startsWith(output)) { "Accessor directories overlap" }
        // Keep the generator's outputs untouched. Sync also removes obsolete pages
        // when a locale, string or entire resource type disappears.
        files.sync {
            from(input)
            into(output)
        }
        val useIndex = indexed.get()
        val usePacked = packed.get()
        val page = Regex("""String[0-9]+\.commonMain\.kt""")
        output.walkTopDown().filter { it.isFile && page.matches(it.name) }.forEach { file ->
            val source = file.readText()
            val outlined = outlineStringLayouts(source, useIndex, usePacked)
            if (outlined != source) file.writeText(outlined)
        }
    }
}
