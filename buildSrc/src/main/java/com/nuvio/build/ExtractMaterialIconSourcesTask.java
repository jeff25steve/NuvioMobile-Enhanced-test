package com.nuvio.build;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/** Version-pinned source extraction; no app source or runtime values are task inputs. */
@CacheableTask
public abstract class ExtractMaterialIconSourcesTask extends DefaultTask {
    @InputFile @PathSensitive(PathSensitivity.NONE) public abstract RegularFileProperty getSourceArchive();
    @InputFile @PathSensitive(PathSensitivity.RELATIVE) public abstract RegularFileProperty getSelectionManifest();
    @Input public abstract Property<String> getExpectedArchiveSha256();
    @OutputDirectory public abstract DirectoryProperty getOutputDirectory();
    @Inject protected abstract FileSystemOperations getFileSystemOperations();
    @TaskAction public void extract() throws IOException {
        Path jar=getSourceArchive().get().getAsFile().toPath().toAbsolutePath().normalize();
        Path manifest=getSelectionManifest().get().getAsFile().toPath().toAbsolutePath().normalize();
        Path output=getOutputDirectory().get().getAsFile().toPath().toAbsolutePath().normalize();
        if(jar.startsWith(output)||manifest.startsWith(output)||output.startsWith(jar)||output.startsWith(manifest)||Files.isSymbolicLink(output))throw new IllegalStateException("Icon source input and output overlap");
        getFileSystemOperations().delete(spec->spec.delete(output.toFile()));
        int count=MaterialIconSourceExtractor.extract(jar,manifest,getExpectedArchiveSha256().get(),output);
        getLogger().lifecycle("Extracted {} exact selected Material icon source files",count);
    }
}
