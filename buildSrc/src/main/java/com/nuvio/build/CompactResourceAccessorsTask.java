package com.nuvio.build;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputDirectory;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

/** Owns a distinct output directory; never edits Compose's generator outputs. */
@CacheableTask
public abstract class CompactResourceAccessorsTask extends DefaultTask {
    @InputDirectory @PathSensitive(PathSensitivity.RELATIVE)
    public abstract DirectoryProperty getInputDirectory();
    @OutputDirectory public abstract DirectoryProperty getOutputDirectory();
    @OutputFile public abstract RegularFileProperty getMetricsFile();
    @Input public abstract Property<String> getMode();
    @Inject protected abstract FileSystemOperations getFileSystemOperations();

    private static Path resolvedPath(Path path) throws IOException {
        Path existing=path;
        while(!Files.exists(existing,LinkOption.NOFOLLOW_LINKS))existing=existing.getParent();
        return existing.toRealPath().resolve(existing.relativize(path)).normalize();
    }

    @TaskAction public void compact() throws IOException {
        Path input=getInputDirectory().get().getAsFile().toPath().toAbsolutePath().normalize();
        Path output=getOutputDirectory().get().getAsFile().toPath().toAbsolutePath().normalize();
        Path metrics=getMetricsFile().get().getAsFile().toPath().toAbsolutePath().normalize();
        Path actualInput=resolvedPath(input),actualOutput=resolvedPath(output),actualMetrics=resolvedPath(metrics);
        if(actualInput.startsWith(actualOutput)||actualOutput.startsWith(actualInput)||actualMetrics.startsWith(actualInput)||actualMetrics.startsWith(actualOutput)||Files.isSymbolicLink(input)||Files.isSymbolicLink(output)||Files.isSymbolicLink(metrics)) {
            throw new IllegalStateException("Resource transformation input and outputs overlap");
        }
        String mode=getMode().get();
        if(!mode.equals("encoded")&&!mode.equals("shared"))throw new IllegalStateException("Unknown resource transformation mode");
        // Generated resource source only. No app runtime configuration or resource
        // asset data is read, and the task has no external/toolchain dependencies.
        List<Path> paths=new ArrayList<>();long total=0;int fileCount=0;
        try(var stream=Files.walk(input,32)) {
            var iterator=stream.iterator();
            while(iterator.hasNext()) {
                if(paths.size()>=20_000)throw new IllegalStateException("Generated resource directory inventory exceeds bound");
                paths.add(iterator.next());
            }
        }
        paths.sort(Comparator.naturalOrder());
        for(Path path:paths){
            if(Files.isSymbolicLink(path)||!Files.isRegularFile(path)&&!Files.isDirectory(path))throw new IllegalStateException("Unexpected generated resource source path");
            if(Files.isDirectory(path)&&input.relativize(path).getNameCount()>=32)throw new IllegalStateException("Generated resource source depth exceeds bound");
            if(Files.isRegularFile(path)){
                total+=Files.size(path);fileCount++;
                if(total>128L*1024*1024||fileCount>10_000)throw new IllegalStateException("Unexpected generated resource source inventory");
            }
        }
        getFileSystemOperations().sync(spec->{spec.from(input.toFile());spec.into(output.toFile());});
        int candidates=0,changed=0,items=0,encoded=0,shared=0;long originalBytes=0,compactedBytes=0;
        for(Path path:paths){
            if(!Files.isRegularFile(path)||!path.getFileName().toString().matches("String[0-9]+\\.commonMain\\.kt"))continue;
            candidates++;long size=Files.size(path);originalBytes+=size;
            Path target=output.resolve(input.relativize(path)).normalize();
            if(!target.startsWith(output))throw new IllegalStateException("Unexpected output resource path");
            if(size>8L*1024*1024){compactedBytes+=size;continue;}
            String original=Files.readString(path,StandardCharsets.UTF_8);
            var result=ResourceAccessorCompactor.compact(original,mode.equals("shared"));
            if(result.changed()){
                Files.writeString(target,result.source(),StandardCharsets.UTF_8);
                changed++;items+=result.items();encoded+=result.encodedGroups();shared+=result.sharedGroups();
            }
            compactedBytes+=Files.size(target);
        }
        Files.createDirectories(metrics.getParent());
        String summary="{\"mode\":\""+mode+"\",\"candidate_files\":"+candidates+",\"changed_files\":"+changed+",\"items\":"+items+",\"encoded_groups\":"+encoded+",\"shared_groups\":"+shared+",\"original_bytes\":"+originalBytes+",\"compacted_bytes\":"+compactedBytes+"}\n";
        Files.writeString(metrics,summary,StandardCharsets.UTF_8);
        getLogger().lifecycle("Compose resource compaction: {} of {} candidate files; {} encoded groups, {} shared groups",changed,candidates,encoded,shared);
    }
}
